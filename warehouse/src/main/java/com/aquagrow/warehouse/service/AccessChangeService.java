package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.AccessChangeApproval;
import com.aquagrow.warehouse.dto.AccessChangeRequest;
import com.aquagrow.warehouse.dto.AccessChangeResponse;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.AccessChangeStatus;
import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.model.FeedAccessChange;
import com.aquagrow.warehouse.repository.FeedAccessChangeRepository;
import com.aquagrow.warehouse.repository.FeedAccessRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Farms ask to extend or widen an approved access, and the operator decides. The access works on its present terms
 * until a change is approved, and keeps its token after.
 *
 * Everything here first locks the access's row, as drawing, revoking and closing do, so that a draw sees either the
 * old terms or the new ones.
 *
 * {@link #approve}, {@link #decline} and {@link #findAll} act on other companies, so the operator calls them inside
 * {@code OperatorScope}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class AccessChangeService {

    private final FeedAccessChangeRepository changes;
    private final FeedAccessRepository accesses;
    private final AccessService accessService;
    private final CompanyService companies;
    private final LateEntry lateEntry;
    private final EntityManager entityManager;

    /**
     * The account that holds the access asks for more. It replaces a change that is still waiting; asking for the
     * same again returns the waiting one.
     */
    public FeedAccessChange ask(String accessId, AccessChangeRequest request) {
        companies.requireEnrolled();
        FeedAccess access = accessService.lockForUpdate(accessId);
        AccessService.requireAccount(access);
        if (access.getStatus() != AccessStatus.APPROVED) {
            throw new BusinessException("Only an approved access can be changed; this one is "
                    + access.getStatus().name().toLowerCase(Locale.ROOT));
        }
        if (accessService.isSuperseded(access)) {
            throw new BusinessException("This batch has a newer request for feed, so this access cannot be changed");
        }
        LocalDate today = accessService.today();
        Optional<FeedAccessChange> waiting = changes.findByAccessIdAndStatus(accessId, AccessChangeStatus.PENDING);
        if (waiting.isEmpty() && !lateEntry.isDrawable(access, today)) {
            throw new BusinessException("This access has ended. Request feed access again");
        }
        List<String> feedTypes = widened(access.getFeedTypes(), request.feedTypes());
        BigDecimal maxKg = request.maxKgPerDay();
        StockService.requireDecimal(maxKg, 14, 3, "The daily maximum");
        LocalDate validTo = request.validTo();
        if (waiting.isPresent() && asksFor(waiting.get(), feedTypes, maxKg, validTo)) {
            return waiting.get();
        }
        requireNoLess(access, maxKg, validTo);
        requireNotPassed(validTo, today);
        if (isUnchanged(access, feedTypes, maxKg, validTo)) {
            throw new BusinessException("Change at least one value");
        }
        // Flushed before the new one is stored: only one may be pending
        waiting.ifPresent(change -> close(change, AccessChangeStatus.REPLACED));
        log.info("Account {} of company {} asks to change access {}", access.getAccountId(), access.getTenantId(),
                accessId);
        return changes.saveAndFlush(FeedAccessChange.builder()
                .tenantId(access.getTenantId())
                .accountId(access.getAccountId())
                .accessId(accessId)
                .askedFeedTypes(feedTypes)
                .askedMaxKgPerDay(maxKg)
                .askedValidTo(validTo)
                .build());
    }

    /** Gives the access its new terms, which lie between the present ones and those asked for. */
    public FeedAccessChange approve(String changeId, AccessChangeApproval approval) {
        AccessService.requireOperator();
        FeedAccessChange change = find(changeId);
        FeedAccess access = accessService.lockForUpdate(change.getAccessId());
        requireWaiting(change);
        List<String> feedTypes = asAsked(change, widened(access.getFeedTypes(), approval.feedTypes()));
        BigDecimal maxKg = approval.maxKgPerDay();
        StockService.requireDecimal(maxKg, 14, 3, "The daily maximum");
        LocalDate validTo = approval.validTo();
        requireNoLess(access, maxKg, validTo);
        requireNoMoreThanAsked(change, maxKg, validTo);
        requireNotPassed(validTo, accessService.today());
        if (isUnchanged(access, feedTypes, maxKg, validTo)) {
            throw new BusinessException("Grant at least one change, or decline it");
        }
        recordPrevious(change, access);
        change.setGrantedFeedTypes(feedTypes);
        change.setGrantedMaxKgPerDay(maxKg);
        change.setGrantedValidTo(validTo);
        access.setFeedTypes(new ArrayList<>(feedTypes));
        access.setMaxKgPerDay(maxKg);
        access.setValidTo(validTo);
        accesses.saveAndFlush(access);
        return close(change, AccessChangeStatus.APPROVED);
    }

    /** Leaves the access as it is. */
    public FeedAccessChange decline(String changeId) {
        AccessService.requireOperator();
        FeedAccessChange change = find(changeId);
        FeedAccess access = accessService.lockForUpdate(change.getAccessId());
        requireWaiting(change);
        recordPrevious(change, access);
        return close(change, AccessChangeStatus.DECLINED);
    }

    /** Every company's changes, newest first, or those with one status. */
    @Transactional(readOnly = true)
    public List<FeedAccessChange> findAll(AccessChangeStatus status) {
        AccessService.requireOperator();
        Sort newestFirst = Sort.by(Sort.Direction.DESC, "createdAt");
        return status == null ? changes.findAll(newestFirst) : changes.findByStatus(status, newestFirst);
    }

    /** @param companyNames by company id, for the operator; empty for a farm */
    @Transactional(readOnly = true)
    public List<AccessChangeResponse> toResponses(List<FeedAccessChange> found, Map<String, String> companyNames) {
        Map<String, FeedAccess> byId = accesses.findAllById(found.stream().map(FeedAccessChange::getAccessId)
                .distinct().toList()).stream().collect(Collectors.toMap(FeedAccess::getId, Function.identity()));
        return found.stream().map(change -> AccessChangeResponse.of(change, byId.get(change.getAccessId()),
                companyNames.get(change.getTenantId()))).toList();
    }

    @Transactional(readOnly = true)
    public AccessChangeResponse toResponse(FeedAccessChange change) {
        return toResponses(List.of(change), Map.of()).getFirst();
    }

    private FeedAccessChange find(String changeId) {
        return changes.findById(changeId).orElseThrow(() -> new BusinessException("There is no such change"));
    }

    /** Read again now that the access is locked: it may have been decided, replaced or cancelled meanwhile. */
    private void requireWaiting(FeedAccessChange change) {
        entityManager.refresh(change);
        if (change.getStatus() != AccessChangeStatus.PENDING) {
            throw new BusinessException("This change is no longer waiting: it was "
                    + change.getStatus().name().toLowerCase(Locale.ROOT));
        }
    }

    private FeedAccessChange close(FeedAccessChange change, AccessChangeStatus status) {
        log.info("Change {} of access {} becomes {}", change.getId(), change.getAccessId(), status);
        change.setStatus(status);
        change.setDecidedAt(Instant.now());
        return changes.saveAndFlush(change);
    }

    private static void recordPrevious(FeedAccessChange change, FeedAccess access) {
        change.setPreviousFeedTypes(new ArrayList<>(access.getFeedTypes()));
        change.setPreviousMaxKgPerDay(access.getMaxKgPerDay());
        change.setPreviousValidTo(access.getValidTo());
    }

    /** The present feed types as they are spelled, then the new ones. Every present one must be among those given. */
    private static List<String> widened(List<String> present, List<String> given) {
        Map<String, String> added = new LinkedHashMap<>();
        AccessService.distinctFeedTypes(given).forEach(feedType -> added.put(AccessService.key(feedType), feedType));
        List<String> all = new ArrayList<>();
        for (String feedType : present) {
            if (added.remove(AccessService.key(feedType)) == null) {
                throw new BusinessException(feedType + " cannot be removed from this access");
            }
            all.add(feedType);
        }
        all.addAll(added.values());
        return all;
    }

    private static void requireNoLess(FeedAccess access, BigDecimal maxKg, LocalDate validTo) {
        if (maxKg.compareTo(access.getMaxKgPerDay()) < 0) {
            throw new BusinessException("The daily maximum cannot be less than the " + plain(access.getMaxKgPerDay())
                    + " kg of this access");
        }
        if (validTo.isBefore(access.getValidTo())) {
            throw new BusinessException("The last valid date cannot be before " + access.getValidTo()
                    + ", when this access ends");
        }
    }

    /** The granted feed types as the farm spelled them. Each must have been asked for. */
    private static List<String> asAsked(FeedAccessChange change, List<String> granted) {
        Map<String, String> asked = change.getAskedFeedTypes().stream()
                .collect(Collectors.toMap(AccessService::key, Function.identity()));
        List<String> spelled = new ArrayList<>();
        for (String feedType : granted) {
            String name = asked.get(AccessService.key(feedType));
            if (name == null) {
                throw new BusinessException(feedType + " was not asked for");
            }
            spelled.add(name);
        }
        return spelled;
    }

    private static void requireNoMoreThanAsked(FeedAccessChange change, BigDecimal maxKg, LocalDate validTo) {
        if (maxKg.compareTo(change.getAskedMaxKgPerDay()) > 0) {
            throw new BusinessException("The daily maximum cannot be more than the "
                    + plain(change.getAskedMaxKgPerDay()) + " kg asked for");
        }
        if (validTo.isAfter(change.getAskedValidTo())) {
            throw new BusinessException("The last valid date cannot be after " + change.getAskedValidTo()
                    + ", as asked");
        }
    }

    private static void requireNotPassed(LocalDate validTo, LocalDate today) {
        if (validTo.isBefore(today)) {
            throw new BusinessException("The last valid date has already passed");
        }
    }

    private static boolean isUnchanged(FeedAccess access, List<String> feedTypes, BigDecimal maxKg,
                                       LocalDate validTo) {
        // Neither fewer types nor lower values get this far
        return feedTypes.size() == access.getFeedTypes().size() && maxKg.compareTo(access.getMaxKgPerDay()) == 0
                && validTo.equals(access.getValidTo());
    }

    private static boolean asksFor(FeedAccessChange change, List<String> feedTypes, BigDecimal maxKg,
                                   LocalDate validTo) {
        return keys(change.getAskedFeedTypes()).equals(keys(feedTypes))
                && maxKg.compareTo(change.getAskedMaxKgPerDay()) == 0 && validTo.equals(change.getAskedValidTo());
    }

    private static List<String> keys(List<String> feedTypes) {
        return feedTypes.stream().map(AccessService::key).sorted().toList();
    }

    private static String plain(BigDecimal kg) {
        return kg.stripTrailingZeros().toPlainString();
    }
}
