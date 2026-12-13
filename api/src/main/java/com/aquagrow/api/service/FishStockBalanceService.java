package com.aquagrow.api.service;

import com.aquagrow.api.dto.AvailableFishStock;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.FishStockBalance;
import com.aquagrow.api.model.FishType;
import com.aquagrow.api.repository.FishStockBalanceRepository;
import com.aquagrow.api.repository.FishTypeRepository;
import com.aquagrow.api.security.TenantGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps {@link FishStockBalance} (the live, per pond/fish-type running
 * count) in sync with every code path that records a quantity-changing
 * {@code FishStockEvent}. Mirrors the existing restore/deduct pattern
 * used for {@code FeedStock}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FishStockBalanceService {

    private final FishStockBalanceRepository fishStockBalanceRepository;
    private final FishTypeRepository fishTypeRepository;

    /**
     * Adds a signed delta to the live balance for a pond/fish-type/tenant,
     * creating the row if it doesn't exist yet (e.g. the very first
     * seeding event for that combination).
     */
    @Transactional
    public void adjustBalance(String tenantId, String pondId, String fishTypeId, int delta) {
        if (delta == 0) {
            return;
        }

        if (delta > 0) {
            // The upsert is native SQL, so the entity listener that guards new rows does not run for it.
            TenantGuard.checkPersist(FishStockBalance.builder().tenantId(tenantId).build());
            fishStockBalanceRepository.upsertBalance(
                    UUID.randomUUID().toString(), tenantId, pondId, fishTypeId, delta);
        } else if (fishStockBalanceRepository.incrementBalance(tenantId, pondId, fishTypeId, delta) == 0) {
            // No row, or a row that is too low: a negative delta never creates or overdraws one.
            int available = fishStockBalanceRepository
                    .findByTenantIdAndPondIdAndFishTypeId(tenantId, pondId, fishTypeId)
                    .map(FishStockBalance::getBalance)
                    .orElse(0);
            throw new BusinessException(String.format(
                    "Requested count (%d) exceeds available stock (%d) for this fish type in this pond.",
                    -delta, available));
        }
        log.debug("Adjusted fish stock balance by {} (pond: {}, fishType: {}, tenant: {})",
                delta, pondId, fishTypeId, tenantId);
    }

    /**
     * Live, per fish-type available count for a pond — read directly
     * from the balance table (O(1) per fish type, no event aggregation).
     * A fish type with zero remaining balance is still included (shown
     * as zero), not omitted, so an operator sees it ran out rather than
     * it looking like it was never stocked.
     */
    @Transactional(readOnly = true)
    public List<AvailableFishStock> getAvailableStock(String tenantId, String pondId) {
        List<FishStockBalance> balances = fishStockBalanceRepository.findByTenantIdAndPondId(tenantId, pondId);

        Map<String, String> fishTypeNames = fishTypeRepository.findByTenantId(tenantId).stream()
                .collect(java.util.stream.Collectors.toMap(FishType::getId, FishType::getName, (a, b) -> a, HashMap::new));

        return balances.stream()
                .map(b -> new AvailableFishStock(
                        b.getFishTypeId(),
                        fishTypeNames.getOrDefault(b.getFishTypeId(), "Unknown"),
                        b.getBalance()))
                .toList();
    }
}
