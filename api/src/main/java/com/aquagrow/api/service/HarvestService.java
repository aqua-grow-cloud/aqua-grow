package com.aquagrow.api.service;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Example;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Service layer for Harvest operations.
 * Encapsulates business logic for harvest logging, stock events, and batch closure.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HarvestService {

    private final HarvestLogRepository harvestLogRepository;
    private final BatchRepository batchRepository;
    private final PondRepository pondRepository;
    private final FishStockEventRepository fishStockEventRepository;
    private final FishTypeRepository fishTypeRepository;
    private final FishStockBalanceRepository fishStockBalanceRepository;
    private final FishStockBalanceService fishStockBalanceService;
    private final ApplicationEventPublisher events;

    /**
     * Get all harvest logs with optional filtering.
     */
    public List<HarvestLog> getAllHarvestLogs(String batchId, String fishTypeId, String pondId) {
        HarvestLog probe = HarvestLog.builder()
                .batchId(batchId)
                .fishTypeId(fishTypeId)
                .pondId(pondId)
                .build();
        return harvestLogRepository.findAll(Example.of(probe));
    }

    /**
     * Get harvest logs by batch ID.
     */
    public List<HarvestLog> getHarvestLogsByBatch(String batchId) {
        return harvestLogRepository.findByBatchId(batchId);
    }

    /**
     * Record a harvest event.
     * Automatically validates and recalculates rates based on cultivation type,
     * atomically guards against over-harvest against the live stock balance,
     * creates stock events, and handles batch closure if final harvest.
     */
    @Transactional
    public HarvestLog recordHarvest(HarvestLog harvestLog) {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            throw new BusinessException("Tenant context is required");
        }

        // Validate and recalculate harvest values based on cultivation type
        validateAndRecalculateHarvest(harvestLog);

        // Atomic over-harvest guard (FRS-005, NFR-004, ADR-002): reject before
        // anything is created if the requested count exceeds the live balance.
        if (harvestLog.getCount() != null && harvestLog.getCount() > 0) {
            deductStock(tenantId, harvestLog.getPondId(), harvestLog.getFishTypeId(), harvestLog.getCount());
        }

        harvestLog.setTenantId(tenantId);
        HarvestLog savedLog = harvestLogRepository.save(harvestLog);
        log.info("Recorded harvest: {} for batch: {}, pond: {} (by {}, tenant: {})",
            savedLog.getId(), savedLog.getBatchId(), savedLog.getPondId(), actingUser(), tenantId);

        // Create stock event for harvest
        if (savedLog.getCount() != null && savedLog.getCount() > 0) {
            createHarvestStockEvent(savedLog);
        }

        // Handle batch closure if final harvest
        if (Boolean.TRUE.equals(harvestLog.getIsFinal()) && harvestLog.getBatchId() != null) {
            handleFinalHarvest(harvestLog, tenantId);
        }

        return savedLog;
    }

    /**
     * Best-effort acting-user identifier for audit logging (NFR-005).
     * Falls back to "unknown" outside a real security context (e.g. tests).
     */
    private String actingUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null ? authentication.getName() : "unknown";
    }

    /**
     * Update an existing harvest log.
     * Re-validates and recalculates rates from the submitted values. Pond
     * and fish type are immutable once a log exists (FRS-008); flipping
     * {@code isFinal} runs or reverses the same batch-closure logic as
     * create, unless the pond has moved on to a different batch since,
     * in which case the whole update is blocked (FRS-010). The batch
     * of a final harvest is fixed until its final mark is removed.
     */
    @Transactional
    public HarvestLog updateHarvestLog(String id, HarvestLog updated) {
        String tenantId = TenantContext.getTenantId();
        HarvestLog existing = harvestLogRepository.findById(id)
                .orElseThrow(() -> new BusinessException("Harvest log not found: " + id));

        if (!existing.getTenantId().equals(tenantId)) {
            throw new BusinessException("Access denied for harvest log: " + id);
        }

        boolean pondChanged = updated.getPondId() != null && !updated.getPondId().equals(existing.getPondId());
        boolean fishTypeChanged = updated.getFishTypeId() != null && !updated.getFishTypeId().equals(existing.getFishTypeId());
        if (pondChanged || fishTypeChanged) {
            throw new BusinessException("Pond and fish type cannot be changed on an existing harvest log.");
        }

        boolean wasFinal = Boolean.TRUE.equals(existing.getIsFinal());
        boolean willBeFinal = Boolean.TRUE.equals(updated.getIsFinal());

        // A final harvest has closed its batch, so moving it would leave that batch closed
        // or reopen the wrong one. A missing batch counts as a change: the save would clear it.
        if (wasFinal && !Objects.equals(existing.getBatchId(), updated.getBatchId())) {
            throw new BusinessException("The batch of a final harvest cannot be changed. "
                    + "Remove the final mark first and save, then change the batch.");
        }

        // Block before anything is changed if un-finalizing would conflict
        // with a pond that's since moved on to a different batch (FRS-010).
        if (wasFinal && !willBeFinal && existing.getBatchId() != null) {
            checkPondConsistentWithBatch(existing.getPondId(), existing.getBatchId());
        }

        // Preserve identity fields
        updated.setId(id);
        updated.setTenantId(tenantId);
        updated.setPondId(existing.getPondId());
        updated.setFishTypeId(existing.getFishTypeId());

        // Re-validate and recalculate financials
        validateAndRecalculateHarvest(updated);

        // Move the live balance by the change in count, under the same over-harvest guard as create.
        // Read the old count before save: merging overwrites the managed entity.
        int oldCount = existing.getCount() != null ? existing.getCount() : 0;
        int newCount = updated.getCount() != null ? updated.getCount() : 0;
        if (newCount > oldCount) {
            deductStock(tenantId, updated.getPondId(), updated.getFishTypeId(), newCount - oldCount);
        } else if (newCount < oldCount) {
            fishStockBalanceService.adjustBalance(tenantId, updated.getPondId(), updated.getFishTypeId(), oldCount - newCount);
        }

        HarvestLog saved = harvestLogRepository.save(updated);
        log.info("Updated harvest log: {} for tenant: {} (by {})", id, tenantId, actingUser());

        syncHarvestStockEvent(saved);

        if (!wasFinal && willBeFinal && saved.getBatchId() != null) {
            handleFinalHarvest(saved, tenantId);
        } else if (wasFinal && !willBeFinal && existing.getBatchId() != null) {
            reverseFinalHarvestClosure(existing.getBatchId(), existing.getPondId(), existing.getFishTypeId(), tenantId);
        }

        return saved;
    }

    /**
     * Delete a harvest log by ID. Also deletes the matching stock event,
     * restores the fish-stock balance it deducted, and — if it was a
     * final harvest — reverses the batch-closure effects, unless the
     * pond has since been reassigned to a different batch, in which case
     * the whole delete is blocked (FRS-009, FRS-010, ADR-003).
     */
    @Transactional
    public void deleteHarvestLog(String id) {
        String tenantId = TenantContext.getTenantId();
        HarvestLog existing = harvestLogRepository.findById(id)
                .orElseThrow(() -> new BusinessException("Harvest log not found: " + id));

        if (!existing.getTenantId().equals(tenantId)) {
            throw new BusinessException("Access denied for harvest log: " + id);
        }

        boolean wasFinal = Boolean.TRUE.equals(existing.getIsFinal());

        // Block before anything is deleted if reversing this final harvest
        // would conflict with a pond that's since moved to a different batch.
        if (wasFinal && existing.getBatchId() != null) {
            checkPondConsistentWithBatch(existing.getPondId(), existing.getBatchId());
        }

        harvestLogRepository.deleteById(id);

        fishStockEventRepository.findByTypeAndReferenceId(FishStockEventType.HARVEST, id)
                .ifPresent(fishStockEventRepository::delete);

        // Restore the balance this harvest deducted — the balance table is a
        // derived cache of the event ledger (ADR-002/07-data-model.md); deleting
        // the event without restoring the balance would leave it permanently wrong.
        if (existing.getCount() != null && existing.getCount() > 0) {
            fishStockBalanceService.adjustBalance(tenantId, existing.getPondId(), existing.getFishTypeId(), existing.getCount());
        }

        if (wasFinal && existing.getBatchId() != null) {
            reverseFinalHarvestClosure(existing.getBatchId(), existing.getPondId(), existing.getFishTypeId(), tenantId);
        }

        log.info("Deleted harvest log: {} for tenant: {} (by {})", id, tenantId, actingUser());
    }

    // ========== Private Helper Methods ==========

    /**
     * Throws if reversing a final-harvest closure would conflict with a
     * pond that's since been reassigned to a different batch (ADR-003,
     * FRS-010). Call this before any mutation — it changes nothing itself.
     * Shared between edit ({@code updateHarvestLog}) and delete
     * ({@code deleteHarvestLog}, added in STORY-006).
     */
    private void checkPondConsistentWithBatch(String pondId, String batchId) {
        if (pondId == null || batchId == null) {
            return;
        }
        pondRepository.findById(pondId).ifPresent(pond -> {
            if (pond.getCurrentBatchId() != null && !pond.getCurrentBatchId().equals(batchId)) {
                log.info("Blocked un-finalize/delete by {}: pond {} has moved on to batch {} since batch {} closed it",
                        actingUser(), pondId, pond.getCurrentBatchId(), batchId);
                throw new BusinessException(
                        "Cannot modify: pond has been reassigned to a different batch since this harvest closed it. Correct this manually.");
            }
        });
    }

    /**
     * Pure mutation: reverses a final-harvest closure (seeds back to
     * Active, pond assignment restored). Caller must have already passed
     * {@link #checkPondConsistentWithBatch}.
     */
    private void reverseFinalHarvestClosure(String batchId, String pondId, String fishTypeId, String tenantId) {
        batchRepository.findById(batchId).ifPresent(batch -> {
            if (batch.getFishSeeds() != null) {
                batch.getFishSeeds().forEach(seed -> {
                    if (fishTypeId.equalsIgnoreCase(seed.getFishTypeId())) {
                        seed.setStatus("Active");
                    }
                });
                batchRepository.save(batch);
                events.publishEvent(new BatchSeedsChangedEvent(batch));
            }
        });

        if (pondId != null) {
            pondRepository.findById(pondId).ifPresent(pond -> {
                pond.setCurrentBatchId(batchId);
                pondRepository.save(pond);
            });
        }

        log.info("Reversed final harvest closure for batch {} (pond: {}, fishType: {}, tenant: {}, by: {})",
                batchId, pondId, fishTypeId, tenantId, actingUser());
    }

    /**
     * Validates and recalculates harvest values based on cultivation type.
     * For Shrimp: Uses basic rate directly (no discount, no commission, no rate adjustment)
     * For Fish: Applies 5% discount, adjusts rate based on ABW, applies commission
     */
    private void validateAndRecalculateHarvest(HarvestLog harvestLog) {
        if (harvestLog.getFishTypeId() == null || harvestLog.getFishTypeId().isEmpty()) {
            throw new BusinessException("Fish type is required for harvest validation");
        }

        // Get fish type to determine cultivation type
        FishType fishType = fishTypeRepository.findById(harvestLog.getFishTypeId())
                .orElseThrow(() -> new BusinessException("Fish type not found: " + harvestLog.getFishTypeId()));

        CultivationType cultivationType = fishType.getCultivationType();
        if (cultivationType == null) {
            cultivationType = CultivationType.OTHER; // Default to OTHER if not set
        }

        // A negative count would add fish back to stock.
        if (harvestLog.getCount() != null && harvestLog.getCount() < 0) {
            throw new BusinessException("Fish count cannot be negative");
        }

        Double biomass = harvestLog.getBiomassWeight();
        Double basicRate = harvestLog.getBasicRate();
        Double avgWeightGrams = harvestLog.getAvgWeightGrams();

        if (biomass == null || biomass <= 0) {
            throw new BusinessException("Biomass weight must be greater than 0");
        }
        if (basicRate == null || basicRate <= 0) {
            throw new BusinessException("Basic rate must be greater than 0");
        }
        // The average weight drives the rate, so derive it here rather than trusting the client to send it.
        Integer count = harvestLog.getCount();
        if (count != null && count > 0) {
            avgWeightGrams = biomass * 1000 / count;
            harvestLog.setAvgWeightGrams(avgWeightGrams);
        }
        if (avgWeightGrams == null) {
            avgWeightGrams = 0.0;
        }

        // Calculate discount based on cultivation type
        double discountPercentage;
        double discountWeight;
        double actualWeight;

        if (cultivationType == CultivationType.SHRIMP) {
            // Shrimp: No discount
            discountPercentage = 0.0;
            discountWeight = 0.0;
            actualWeight = biomass;
        } else {
            // Fish: 5% discount
            discountPercentage = 0.05;
            discountWeight = biomass * discountPercentage;
            actualWeight = biomass - discountWeight;
        }

        // Calculate final rate based on cultivation type
        double finalRate;
        if (cultivationType == CultivationType.SHRIMP) {
            // Shrimp: Use basic rate directly (no adjustment)
            finalRate = basicRate;
            log.debug("Shrimp harvest - using basic rate directly: {}", basicRate);
        } else {
            // Fish: Apply rate adjustment based on average weight
            // If avgWeight < 1000g (1kg), reduce rate by 0.02 per gram below 1000g
            finalRate = basicRate;
            if (avgWeightGrams > 0 && avgWeightGrams < 1000) {
                finalRate = basicRate - (1000 - avgWeightGrams) * 0.02;
            }
            log.debug("Fish harvest - calculated rate: {} (basic: {}, avgWeight: {}g)", 
                finalRate, basicRate, avgWeightGrams);
        }

        // Calculate commission and revenue
        Double commissionRateValue = harvestLog.getCommissionRate();
        if (commissionRateValue == null) {
            commissionRateValue = 0.0;
        }
        // Shrimp carries no commission, whatever the client sends
        if (cultivationType == CultivationType.SHRIMP) {
            commissionRateValue = 0.0;
            harvestLog.setCommissionRate(0.0);
        }
        
        double commission = (actualWeight * finalRate) * (commissionRateValue / 100);
        double revenue = (actualWeight * finalRate) - commission;

        // Set validated and recalculated values
        harvestLog.setDiscountWeight(discountWeight);
        harvestLog.setActualWeight(actualWeight);
        harvestLog.setFinalRate(finalRate);
        harvestLog.setCommission(commission);
        harvestLog.setRevenue(revenue);

        log.info("Harvest validated for {} - Type: {}, Biomass: {}kg, Discount: {}%, FinalRate: ₹{}, Revenue: ₹{}", 
            fishType.getName(), cultivationType, biomass, discountPercentage * 100, finalRate, revenue);
    }

    /** Atomically takes fish out of the live balance, rejecting a request larger than what is left. */
    private void deductStock(String tenantId, String pondId, String fishTypeId, int count) {
        if (fishStockBalanceRepository.deductBalance(tenantId, pondId, fishTypeId, count) > 0) {
            return;
        }
        int available = fishStockBalanceRepository
                .findByTenantIdAndPondIdAndFishTypeId(tenantId, pondId, fishTypeId)
                .map(FishStockBalance::getBalance)
                .orElse(0);
        log.info("Harvest rejected (over-harvest) by {} (tenant: {}): pond={}, fishType={}, requested={}, available={}",
                actingUser(), tenantId, pondId, fishTypeId, count, available);
        throw new BusinessException(String.format(
                "Requested count (%d) exceeds available stock (%d) for this fish type in this pond.",
                count, available));
    }

    /** Keeps the ledger event of an edited harvest in step with the log. */
    private void syncHarvestStockEvent(HarvestLog harvestLog) {
        boolean hasFish = harvestLog.getCount() != null && harvestLog.getCount() > 0;
        fishStockEventRepository.findByTypeAndReferenceId(FishStockEventType.HARVEST, harvestLog.getId())
                .ifPresentOrElse(event -> {
                    if (hasFish) {
                        // The event must name a batch, so a log sent without one leaves it where it is
                        if (harvestLog.getBatchId() != null) {
                            event.setBatchId(harvestLog.getBatchId());
                        }
                        event.setQuantityDelta(-harvestLog.getCount());
                        event.setDate(harvestLog.getDate());
                        event.setAvgWeightGram(harvestLog.getAvgWeightGrams());
                        fishStockEventRepository.save(event);
                    } else {
                        fishStockEventRepository.delete(event);
                    }
                }, () -> {
                    if (hasFish) {
                        createHarvestStockEvent(harvestLog);
                    }
                });
    }

    private void createHarvestStockEvent(HarvestLog harvestLog) {
        FishStockEvent event = FishStockEvent.builder()
                .pondId(harvestLog.getPondId())
                .batchId(harvestLog.getBatchId())
                .date(harvestLog.getDate())
                .type(FishStockEventType.HARVEST)
                .fishTypeId(harvestLog.getFishTypeId())
                .quantityDelta(-harvestLog.getCount())  // Negative delta for harvest
                .avgWeightGram(harvestLog.getAvgWeightGrams())
                .referenceId(harvestLog.getId())
                .tenantId(harvestLog.getTenantId())
                .build();

        fishStockEventRepository.save(event);
        log.debug("Created harvest stock event: {} fish from pond: {}", harvestLog.getCount(), harvestLog.getPondId());
    }

    private void handleFinalHarvest(HarvestLog harvestLog, String tenantId) {
        batchRepository.findById(harvestLog.getBatchId()).ifPresent(batch -> {
            String targetTypeId = harvestLog.getFishTypeId();

            // Mark seeds as harvested
            if (batch.getFishSeeds() != null) {
                markSeedsAsHarvested(batch, targetTypeId);
                
                // Clear pond assignments if no active seeds remain
                clearPondAssignmentsIfNeeded(batch);
                
                batchRepository.save(batch);
                // Closes the batch's warehouse feed access once every seed is finished
                events.publishEvent(new BatchSeedsChangedEvent(batch));
                log.info("Marked batch {} as final harvest for fishType: {}", 
                    batch.getId(), targetTypeId);
            }
        });
    }

    private void markSeedsAsHarvested(Batch batch, String targetTypeId) {
        batch.getFishSeeds().forEach(seed -> {
            if (targetTypeId.equalsIgnoreCase(seed.getFishTypeId())) {
                seed.setStatus("Harvested");
                log.debug("Marked seed {} as Harvested", seed.getId());
            }
        });
    }

    private void clearPondAssignmentsIfNeeded(Batch batch) {
        // Get all ponds affected by this batch
        Set<String> affectedPonds = batch.getFishSeeds().stream()
                .map(FishSeed::getPondId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());

        // For each pond, check if any active seeds remain
        for (String pondId : affectedPonds) {
            boolean pondStillHasActiveSeeds = batch.getFishSeeds().stream()
                    .filter(s -> pondId.equals(s.getPondId()))
                    .anyMatch(s -> "Active".equalsIgnoreCase(s.getStatus()));

            if (!pondStillHasActiveSeeds) {
                clearPondBatchAssignment(pondId, batch.getId());
            }
        }
    }

    private void clearPondBatchAssignment(String pondId, String batchId) {
        pondRepository.findById(pondId).ifPresent(pond -> {
            if (batchId.equals(pond.getCurrentBatchId())) {
                pond.setCurrentBatchId(null);
                pondRepository.save(pond);
                log.info("Cleared currentBatchId from pond: {} (batch completed)", pondId);
            }
        });
    }
}
