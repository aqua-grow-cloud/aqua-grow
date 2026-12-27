package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.AccessApproval;
import com.aquagrow.warehouse.dto.AccessChangeResponse;
import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.dto.AccessResponse;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.AccessChangeStatus;
import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.Company;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.model.FeedAccessChange;
import com.aquagrow.warehouse.repository.FeedAccessChangeRepository;
import com.aquagrow.warehouse.repository.FeedAccessRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Batches ask for feed, the operator decides, and the account that asked collects a token to draw with.
 *
 * Every change of an access first locks its row, so that approving, rejecting, revoking, closing and collecting a
 * token happen one after the other. A new request locks its company's row, so that two cannot both be the open one.
 *
 * The token is never stored or logged: only its SHA-256 is kept, and it is compared in constant time.
 *
 * {@link #approve}, {@link #reject}, {@link #revoke} and {@link #findAll} act on other companies, so the operator
 * calls them inside {@code OperatorScope}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class AccessService {

    private static final List<AccessStatus> OPEN = List.of(AccessStatus.PENDING, AccessStatus.APPROVED);

    private static final int TOKEN_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String NOT_VALID = "The feed token is not valid";

    private final FeedAccessRepository accesses;
    private final FeedAccessChangeRepository changes;
    private final CompanyService companies;
    private final LateEntry lateEntry;
    private final EntityManager entityManager;
    private final Clock clock;

    /** Today in {@code warehouse.time-zone}. */
    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /** A batch of the caller's account asks for feed. Its company must be enrolled and not suspended. */
    public FeedAccess request(AccessRequest request) {
        Caller caller = CallerContext.get();
        Company company = companies.requireEnrolled();
        FeedAccess access = validated(request, caller);
        // Requests of one company wait for each other here, so that only one can be the open one for a batch
        entityManager.refresh(company, LockModeType.PESSIMISTIC_WRITE);
        LocalDate today = today();
        for (FeedAccess existing : accesses.findByAccountIdAndBatchIdAndStatusIn(caller.accountId(),
                access.getBatchId(), OPEN)) {
            if (existing.getStatus() == AccessStatus.PENDING) {
                throw new BusinessException("This batch already has an open request for feed");
            }
            // The api draws on the newest request, so a new one would stop feeding under the current access. An older
            // access is not drawn on any more, so it holds nothing up.
            if (isSuperseded(existing)) {
                continue;
            }
            if (lateEntry.isDrawable(existing, today) || waitingChange(existing).isPresent()) {
                throw new BusinessException("Extend the current access instead");
            }
        }
        log.info("Account {} of company {} asks for feed for batch {}", caller.accountId(), caller.companyId(),
                access.getBatchId());
        return accesses.saveAndFlush(access);
    }

    /** Every request of the caller's company, newest first. */
    @Transactional(readOnly = true)
    public List<FeedAccess> findMine() {
        return accesses.findAll(newestFirst());
    }

    /** Every company's requests, newest first, or those with one status. */
    @Transactional(readOnly = true)
    public List<FeedAccess> findAll(AccessStatus status) {
        requireOperator();
        return status == null ? accesses.findAll(newestFirst()) : accesses.findByStatus(status, newestFirst());
    }

    /**
     * The accesses as callers see them, each with the last change asked for.
     *
     * @param companyNames by company id, for the operator; empty for a farm
     */
    @Transactional(readOnly = true)
    public List<AccessResponse> toResponses(List<FeedAccess> found, Map<String, String> companyNames) {
        if (found.isEmpty()) {
            return List.of();
        }
        LocalDate today = today();
        Map<String, FeedAccessChange> latest = changes.findByAccessIdIn(found.stream().map(FeedAccess::getId).toList())
                .stream().collect(Collectors.toMap(FeedAccessChange::getAccessId, Function.identity(),
                        BinaryOperator.maxBy(Comparator.comparing(FeedAccessChange::getCreatedAt))));
        Set<String> superseded = accesses.findSuperseded(found.stream().map(FeedAccess::getId).toList());
        return found.stream().map(access -> toResponse(access, latest.get(access.getId()),
                companyNames.get(access.getTenantId()), superseded.contains(access.getId()), today)).toList();
    }

    /** One access as its farm, or the operator who decided on it, sees it. */
    @Transactional(readOnly = true)
    public AccessResponse toResponse(FeedAccess access) {
        return toResponses(List.of(access), Map.of()).getFirst();
    }

    /** Whether the batch has a newer request, which the api draws on instead of this access. */
    boolean isSuperseded(FeedAccess access) {
        return !accesses.findSuperseded(List.of(access.getId())).isEmpty();
    }

    private AccessResponse toResponse(FeedAccess access, FeedAccessChange latest, String companyName,
                                      boolean superseded, LocalDate today) {
        boolean drawable = !superseded && lateEntry.isDrawable(access, today);
        // A change sent in time can still be approved after late entry, so the farm may still replace it
        boolean waiting = latest != null && latest.getStatus() == AccessChangeStatus.PENDING;
        return new AccessResponse(access.getId(), access.getTenantId(), companyName, access.getAccountId(),
                access.getBatchId(), access.getBatchName(), List.copyOf(access.getPondNames()),
                List.copyOf(access.getRequestedFeedTypes()), access.getExpectedKgPerDay(),
                access.getRequestedFrom(), access.getRequestedTo(), List.copyOf(access.getFeedTypes()),
                access.getMaxKgPerDay(), access.getValidFrom(), access.getValidTo(), access.getStatus(),
                access.isExpiredOn(today), access.getTokenIssuedAt() != null, access.getCreatedAt(),
                access.getDecidedAt(), lateEntry.lastDay(access), drawable,
                access.getStatus() == AccessStatus.APPROVED && !superseded && (drawable || waiting),
                latest == null ? null : AccessChangeResponse.of(latest, access, companyName));
    }

    /** Grants no more than was asked: fewer feed types, a lower daily maximum, a shorter period. */
    public FeedAccess approve(String id, AccessApproval approval) {
        requireOperator();
        FeedAccess access = lock(id);
        if (access.getStatus() != AccessStatus.PENDING) {
            throw new BusinessException("Only a pending request can be approved; this one is "
                    + describe(access.getStatus()));
        }
        List<String> feedTypes = grantedFeedTypes(access, approval.feedTypes());
        BigDecimal maxKg = approval.maxKgPerDay();
        StockService.requireDecimal(maxKg, 14, 3, "The daily maximum");
        if (maxKg.signum() <= 0) {
            throw new BusinessException("The daily maximum must be more than zero");
        }
        if (maxKg.compareTo(access.getExpectedKgPerDay()) > 0) {
            throw new BusinessException("The daily maximum cannot be more than the " + access.getExpectedKgPerDay()
                    .stripTrailingZeros().toPlainString() + " kg asked for");
        }
        LocalDate from = approval.validFrom();
        LocalDate to = approval.validTo();
        requirePeriod(from, to);
        if (from.isBefore(access.getRequestedFrom()) || to.isAfter(access.getRequestedTo())) {
            throw new BusinessException("The approval must lie within " + access.getRequestedFrom() + " to "
                    + access.getRequestedTo() + ", as asked");
        }
        access.setFeedTypes(feedTypes);
        access.setMaxKgPerDay(maxKg);
        access.setValidFrom(from);
        access.setValidTo(to);
        return decide(access, AccessStatus.APPROVED);
    }

    public FeedAccess reject(String id) {
        requireOperator();
        FeedAccess access = lock(id);
        if (access.getStatus() == AccessStatus.REJECTED) {
            return access;
        }
        if (access.getStatus() != AccessStatus.PENDING) {
            throw new BusinessException("Only a pending request can be rejected; this one is "
                    + describe(access.getStatus()));
        }
        return decide(access, AccessStatus.REJECTED);
    }

    /** Stops an approved access at once, expired or not. Its token no longer works. */
    public FeedAccess revoke(String id) {
        requireOperator();
        FeedAccess access = lock(id);
        if (access.getStatus() == AccessStatus.REVOKED) {
            return access;
        }
        if (access.getStatus() != AccessStatus.APPROVED) {
            throw new BusinessException("Only an approved access can be revoked; this one is "
                    + describe(access.getStatus()));
        }
        return decide(access, AccessStatus.REVOKED);
    }

    /**
     * The account that asked closes its access, when the batch ends. One that is already final stays as it is, so
     * that closing can be repeated until it succeeds.
     */
    public FeedAccess close(String id) {
        FeedAccess access = lock(id);
        requireAccount(access);
        if (!OPEN.contains(access.getStatus())) {
            return access;
        }
        return decide(access, AccessStatus.CLOSED);
    }

    /**
     * The api closes a company's access when the batch ends and no user is signed in. Called inside
     * {@code OperatorScope}; like {@link #close}, it can be repeated.
     */
    public FeedAccess closeAsSystem(String companyId, String id) {
        requireSystem();
        FeedAccess access = lock(id);
        if (!access.getTenantId().equals(companyId)) {
            throw new BusinessException("There is no such access request");
        }
        if (!OPEN.contains(access.getStatus())) {
            return access;
        }
        return decide(access, AccessStatus.CLOSED);
    }

    /**
     * The access, locked until the caller's transaction ends, whatever its state. Draws, returns and cancellations
     * take this lock first, then the stock items'.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public FeedAccess lockForUpdate(String id) {
        return lock(id);
    }

    /**
     * A new token for the account that asked. It replaces the last one, which stops working.
     *
     * @return the token; only its hash is kept, so it cannot be had again
     */
    public String collectToken(String id) {
        companies.requireEnrolled();
        FeedAccess access = lock(id);
        requireAccount(access);
        requireApproved(access);
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        access.setTokenHash(HexFormat.of().formatHex(sha256(token)));
        access.setTokenIssuedAt(Instant.now());
        accesses.saveAndFlush(access);
        log.info("A feed token was collected for access {} by account {}", id, access.getAccountId());
        return token;
    }

    /**
     * The access, locked until the caller's transaction ends, if the caller may draw on it with this token: it
     * belongs to the caller's company and account, the token is the last one collected, and it is approved and not
     * past its days for late entry.
     */
    public FeedAccess requireUsable(String accessId, String token) {
        FeedAccess access = lock(accessId);
        Caller caller = CallerContext.get();
        if (caller == null || !access.getTenantId().equals(caller.companyId())) {
            throw new BusinessException(NOT_VALID);
        }
        requireAccount(access);
        if (token == null || token.isEmpty() || access.getTokenHash() == null
                || !MessageDigest.isEqual(sha256(token), HexFormat.of().parseHex(access.getTokenHash()))) {
            throw new BusinessException(NOT_VALID);
        }
        requireApproved(access);
        return access;
    }

    private FeedAccess decide(FeedAccess access, AccessStatus status) {
        log.info("Access {} of company {} changes from {} to {}", access.getId(), access.getTenantId(),
                access.getStatus(), status);
        access.setStatus(status);
        access.setDecidedAt(Instant.now());
        if (!OPEN.contains(status)) {
            waitingChange(access).ifPresent(change -> {
                change.setStatus(AccessChangeStatus.CANCELLED);
                change.setDecidedAt(access.getDecidedAt());
                changes.saveAndFlush(change);
            });
        }
        return accesses.saveAndFlush(access);
    }

    private Optional<FeedAccessChange> waitingChange(FeedAccess access) {
        return changes.findByAccessIdAndStatus(access.getId(), AccessChangeStatus.PENDING);
    }

    /**
     * Reloads under a row lock. A locking query alone fails on a row this transaction had already read, if another
     * has changed it since. A record of another company is refused by the tenant guard as not found.
     */
    private FeedAccess lock(String id) {
        FeedAccess access = accesses.findById(id)
                .orElseThrow(() -> new BusinessException("There is no such access request"));
        entityManager.refresh(access, LockModeType.PESSIMISTIC_WRITE);
        return access;
    }

    private void requireApproved(FeedAccess access) {
        switch (access.getStatus()) {
            case PENDING -> throw new BusinessException("This access is not approved yet");
            case REJECTED -> throw new BusinessException("This access was rejected");
            case REVOKED -> throw new BusinessException("This access has been revoked");
            case CLOSED -> throw new BusinessException("This access is closed");
            case APPROVED -> {
                if (!lateEntry.isDrawable(access, today())) {
                    throw new BusinessException("This access has expired");
                }
            }
        }
    }

    static void requireAccount(FeedAccess access) {
        Caller caller = CallerContext.get();
        if (caller == null || !access.getAccountId().equals(caller.accountId())) {
            throw new BusinessException("This access belongs to another account of your company");
        }
    }

    static void requireSystem() {
        Caller caller = CallerContext.get();
        if (caller == null || !caller.system()) {
            throw new AccessDeniedException("Only the api's system login may do this");
        }
    }

    /** The tenant guard admits a company's own records, so the operator's actions check the role here too. */
    static void requireOperator() {
        Caller caller = CallerContext.get();
        if (caller == null || !caller.operator()) {
            throw new AccessDeniedException("Only the warehouse operator may do this");
        }
    }

    private FeedAccess validated(AccessRequest request, Caller caller) {
        String batchId = requireText(request.batchId(), "A batch id");
        String batchName = requireText(request.batchName(), "A batch name");
        List<String> ponds = new ArrayList<>();
        for (String pond : request.pondNames() == null ? List.<String>of() : request.pondNames()) {
            String name = requireText(pond, "A pond name");
            if (!ponds.contains(name)) {
                ponds.add(name);
            }
        }
        List<String> feedTypes = distinctFeedTypes(request.feedTypes());
        if (feedTypes.isEmpty()) {
            throw new BusinessException("At least one feed type is needed");
        }
        BigDecimal kg = request.expectedKgPerDay();
        StockService.requireDecimal(kg, 14, 3, "The expected kg per day");
        if (kg.signum() <= 0) {
            throw new BusinessException("The expected kg per day must be more than zero");
        }
        requirePeriod(request.validFrom(), request.validTo());
        return FeedAccess.builder()
                .tenantId(caller.companyId())
                .accountId(caller.accountId())
                .batchId(batchId)
                .batchName(batchName)
                .pondNames(ponds)
                .requestedFeedTypes(feedTypes)
                .expectedKgPerDay(kg)
                .requestedFrom(request.validFrom())
                .requestedTo(request.validTo())
                .build();
    }

    /** The approved feed types, spelled as they were asked for. Each must have been asked for. */
    private static List<String> grantedFeedTypes(FeedAccess access, List<String> approved) {
        Map<String, String> asked = new LinkedHashMap<>();
        access.getRequestedFeedTypes().forEach(feedType -> asked.put(key(feedType), feedType));
        List<String> granted = new ArrayList<>();
        for (String feedType : distinctFeedTypes(approved)) {
            String spelled = asked.get(key(feedType));
            if (spelled == null) {
                throw new BusinessException(feedType + " was not asked for");
            }
            granted.add(spelled);
        }
        if (granted.isEmpty()) {
            throw new BusinessException("At least one feed type must be approved");
        }
        return granted;
    }

    /** Trimmed, and one of each when compared without case, as stock compares them. */
    static List<String> distinctFeedTypes(List<String> feedTypes) {
        Map<String, String> distinct = new LinkedHashMap<>();
        for (String feedType : feedTypes == null ? List.<String>of() : feedTypes) {
            String name = requireText(feedType, "A feed type");
            distinct.putIfAbsent(key(name), name);
        }
        return new ArrayList<>(distinct.values());
    }

    static String key(String feedType) {
        return feedType.trim().toLowerCase(Locale.ROOT);
    }

    private void requirePeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BusinessException("A first and a last valid date are needed");
        }
        if (from.isAfter(to)) {
            throw new BusinessException("The first valid date must not be after the last");
        }
        if (to.isBefore(today())) {
            throw new BusinessException("The last valid date has already passed");
        }
    }

    private static String requireText(String value, String what) {
        if (value == null || value.isBlank() || value.trim().length() > 255) {
            throw new BusinessException(what + " of up to 255 characters is needed");
        }
        return value.trim();
    }

    private static String describe(AccessStatus status) {
        return status.name().toLowerCase(Locale.ROOT);
    }

    private static Sort newestFirst() {
        return Sort.by(Sort.Direction.DESC, "createdAt");
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
