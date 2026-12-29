package com.aquagrow.api.service;

import com.aquagrow.api.dto.FeedAccessChangeRequest;
import com.aquagrow.api.dto.FeedAccessOverview;
import com.aquagrow.api.dto.FeedAccessRequest;
import com.aquagrow.api.dto.FeedAccessView;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.RetryableException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.api.model.Batch;
import com.aquagrow.api.model.FeedAccessLink;
import com.aquagrow.api.model.FishSeed;
import com.aquagrow.api.model.Pond;
import com.aquagrow.api.repository.BatchRepository;
import com.aquagrow.api.repository.FeedAccessLinkRepository;
import com.aquagrow.api.repository.PondRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.warehouse.CompanyFeedStatusService;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.api.warehouse.WarehouseClient;
import com.aquagrow.api.warehouse.WarehouseCalls;
import com.aquagrow.api.warehouse.WarehouseProperties;
import jakarta.persistence.EntityManagerFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.Authentication;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A batch's access to warehouse feed: asking for it, holding its token and closing it when the batch ends.
 * <p>
 * No database transaction is held open across a warehouse call: each method reads and writes in short transactions
 * of its own around the call. Call them outside a transaction.
 */
@Service
@Slf4j
public class FeedAccessService {

    private static final Set<String> FINISHED_SEED = Set.of("harvested", "completed");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration TOKEN_POLL = Duration.ofMillis(200);
    private static final Duration TOKEN_WAIT_MARGIN = Duration.ofSeconds(2);

    private final FeedAccessLinkRepository links;
    private final BatchRepository batches;
    private final PondRepository ponds;
    private final WarehouseClient warehouse;
    private final WarehouseProperties properties;
    private final CompanyFeedStatusService companyStatus;
    private final TransactionTemplate tx;
    private final EntityManagerFactory entityManagerFactory;

    public FeedAccessService(FeedAccessLinkRepository links, BatchRepository batches, PondRepository ponds,
                             WarehouseClient warehouse, WarehouseProperties properties,
                             CompanyFeedStatusService companyStatus, PlatformTransactionManager transactionManager,
                             EntityManagerFactory entityManagerFactory) {
        this.links = links;
        this.batches = batches;
        this.ponds = ponds;
        this.warehouse = warehouse;
        this.properties = properties;
        this.companyStatus = companyStatus;
        this.tx = new TransactionTemplate(transactionManager);
        this.entityManagerFactory = entityManagerFactory;
    }

    /** Whether every seed of the batch is harvested or completed. A batch without seeds has not finished. */
    public static boolean isFinished(Batch batch) {
        return "Completed".equals(batch.getStatus());
    }

    // ---- Reading ----

    /**
     * The account's standing with the warehouse, its requests and what its company may draw.
     *
     * @param batchId only this batch's requests, or every batch's if null
     */
    public FeedAccessOverview overview(String batchId) {
        if (!properties.isConfigured()) {
            return new FeedAccessOverview(false, false, null, false, false, List.of(), List.of(), null);
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        CompanyFeedStatusService.Status status = companyStatus.current();
        // A company that has only asked, or was rejected, is not enrolled
        boolean enrolled = status.mayRequest() || CompanyFeedStatusService.SUSPENDED.equals(status.status());
        if (!status.reachable() || !enrolled) {
            return new FeedAccessOverview(true, status.reachable(), status.status(), enrolled, status.switchedOn(),
                    List.of(), List.of(), loginCompanyName());
        }
        List<WarehouseApi.Availability> availability;
        List<WarehouseApi.Access> accesses;
        try {
            // Requests whose answer was lost are asked again, so that they show and can be drawn on. One that gets
            // no decision now stays for the next time; the overview is still shown.
            try {
                replayUnanswered(tenantId, null, null);
            } catch (BusinessException notNow) {
                log.info("Lost requests for feed of account {} could not be asked again yet: {}", tenantId,
                        notNow.getMessage());
            }
            availability = status.mayRequest() ? warehouse.availability() : List.of();
            accesses = warehouse.myAccesses().stream()
                    .filter(access -> tenantId.equals(access.accountId()))
                    .filter(access -> batchId == null || batchId.equals(access.batchId()))
                    .toList();
        } catch (WarehouseUnavailableException e) {
            return new FeedAccessOverview(true, false, status.status(), true, status.switchedOn(), List.of(),
                    List.of(), loginCompanyName());
        }
        Map<String, FeedAccessLink> held = accesses.isEmpty() ? Map.of()
                : links.findByTenantIdAndAccessIdIn(tenantId, accesses.stream().map(WarehouseApi.Access::id)
                        .toList()).stream()
                .collect(Collectors.toMap(FeedAccessLink::getAccessId, Function.identity(), (a, b) -> a));
        return new FeedAccessOverview(true, true, status.status(), true, status.switchedOn(), availability,
                accesses.stream().map(access -> view(access, held.get(access.id()))).toList(), loginCompanyName());
    }

    /** Asks the warehouse to enrol the signed-in user's company, and answers where the company now stands. */
    public FeedAccessOverview requestEnrolment(String name) {
        if (!properties.isConfigured()) {
            throw new BusinessException("The feed warehouse is not set up");
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        requireTenant();
        companyStatus.remember(warehouse.requestEnrolment(name.trim()));
        return overview(null);
    }

    /** The company's name as the login states it, or null. A branch's company is its parent. */
    private static String loginCompanyName() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return null;
        }
        String claim = StringUtils.hasText(jwt.getClaimAsString("parent_tenant_id"))
                ? "parent_tenant_name" : "tenant_name";
        String name = jwt.getClaimAsString(claim);
        return StringUtils.hasText(name) ? name : null;
    }

    // ---- Asking ----

    /**
     * Asks the warehouse for feed for a batch of the signed-in account. The request is stored before it is sent, so
     * that a retry under the same key sends the very same bytes, however the batch has changed since. A refusal is
     * not kept, as the warehouse does not keep it either.
     */
    public FeedAccessView request(String idempotencyKey, FeedAccessRequest request) {
        if (!properties.isConfigured()) {
            throw new BusinessException("The feed warehouse is not in use");
        }
        if (!StringUtils.hasText(idempotencyKey) || idempotencyKey.length() > 255) {
            throw new BusinessException("An Idempotency-Key header of up to 255 characters is needed");
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        // A request of this batch whose answer was lost, asked again under api's own key. If it asked for the same,
        // it is the answer: the browser just did not get it the first time.
        for (Replayed replayed : replayUnanswered(tenantId, request.batchId(), idempotencyKey)) {
            if (sameRequest(JSON.readValue(replayed.link().getRequestBody(), WarehouseApi.AccessRequest.class),
                    request)) {
                return view(replayed.access(), replayed.link());
            }
        }
        FeedAccessLink link;
        try {
            link = tx.execute(status -> prepare(tenantId, idempotencyKey, request));
        } catch (DataIntegrityViolationException sameKeyAtOnce) {
            // Another request with this key stored its link first: send what it stored
            link = tx.execute(status -> prepare(tenantId, idempotencyKey, request));
        }
        String linkId = Objects.requireNonNull(link).getId();

        WarehouseApi.Access access;
        try {
            access = warehouse.requestAccess(idempotencyKey, link.getRequestBody());
        } catch (WarehouseRefusalException refused) {
            if (refused.isDecision()) {
                dropUnanswered(linkId);
            }
            throw refused;
        }
        return view(access, answered(link, access));
    }

    /**
     * Asks the warehouse to extend or widen an access of the signed-in account. Nothing is stored here: a change
     * whose answer is lost shows in the overview, and asking for the same again returns it.
     */
    public WarehouseApi.AccessChange change(String idempotencyKey, String accessId,
                                            FeedAccessChangeRequest request) {
        if (!properties.isConfigured()) {
            throw new BusinessException("The feed warehouse is not in use");
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        tx.executeWithoutResult(status -> requireChangeable(tenantId, accessId));
        return warehouse.changeAccess(idempotencyKey, accessId, new WarehouseApi.AccessChangeRequest(
                request.feedTypes(), request.maxKgPerDay(), request.validTo()));
    }

    private void requireChangeable(String tenantId, String accessId) {
        FeedAccessLink link = links.findByTenantIdAndAccessIdIn(tenantId, List.of(accessId)).stream().findFirst()
                .orElseThrow(() -> new BusinessException("There is no such access request"));
        if (link.getCloseRequestedAt() != null || link.getClosedAt() != null) {
            throw new BusinessException("This access is closed, so it cannot be changed");
        }
        if (batches.findById(link.getBatchId()).filter(batch -> !isFinished(batch)).isEmpty()) {
            throw new BusinessException("This batch has finished, so its feed access cannot be changed");
        }
    }

    /**
     * Stores the warehouse's id for a request. If the link went meanwhile (a replay saw a refusal the warehouse
     * has since overcome), it is stored again: the warehouse has the request, so api must keep its key and bytes.
     */
    private FeedAccessLink answered(FeedAccessLink link, WarehouseApi.Access access) {
        try {
            return tx.execute(status -> store(link, access));
        } catch (DataIntegrityViolationException storedAtOnce) {
            return tx.execute(status -> store(link, access));
        }
    }

    private FeedAccessLink store(FeedAccessLink link, WarehouseApi.Access access) {
        FeedAccessLink stored = links.findByTenantIdAndRequestKey(link.getTenantId(), link.getRequestKey())
                .orElseGet(() -> FeedAccessLink.builder()
                        .tenantId(link.getTenantId())
                        .companyId(link.getCompanyId())
                        .batchId(link.getBatchId())
                        .requestKey(link.getRequestKey())
                        .requestBody(link.getRequestBody())
                        .createdAt(link.getCreatedAt())
                        .build());
        stored.setAccessId(access.id());
        return links.saveAndFlush(stored);
    }

    private record Replayed(FeedAccessLink link, WarehouseApi.Access access) {
    }

    /**
     * Sends again, under api's own key and with the very same bytes, each request whose answer never arrived, and
     * stores the warehouse's id for it. Only a {@linkplain WarehouseRefusalException#isDecision() decision} drops it,
     * as the warehouse does not keep refused requests either; any other answer keeps the only copy of key and bytes.
     *
     * @param batchId only this batch's, or every batch's if null
     * @param skipKey a key the caller is about to send itself
     * @throws BusinessException the first answer that is not a decision: the warehouse cannot be reached, or turned
     *                           the caller away (401, 403, 409, 429, no signed-in user)
     */
    private List<Replayed> replayUnanswered(String tenantId, String batchId, String skipKey) {
        List<FeedAccessLink> unanswered = batchId == null
                ? links.findByTenantIdAndAccessIdIsNullOrderByCreatedAt(tenantId)
                : links.findByTenantIdAndBatchIdAndAccessIdIsNullOrderByCreatedAt(tenantId, batchId);
        List<Replayed> replayed = new ArrayList<>();
        for (FeedAccessLink link : unanswered) {
            if (link.getRequestKey().equals(skipKey)) {
                continue;
            }
            WarehouseApi.Access access;
            try {
                access = warehouse.requestAccess(link.getRequestKey(), link.getRequestBody());
            } catch (WarehouseRefusalException refused) {
                if (!refused.isDecision()) {
                    throw refused;
                }
                log.info("A lost request for feed of batch {} was refused when asked again: {}", link.getBatchId(),
                        refused.getMessage());
                dropUnanswered(link.getId());
                continue;
            }
            replayed.add(new Replayed(answered(link, access), access));
        }
        return replayed;
    }

    private void dropUnanswered(String linkId) {
        tx.executeWithoutResult(status -> links.findById(linkId)
                .filter(stored -> stored.getAccessId() == null)
                .ifPresent(links::delete));
    }

    private FeedAccessLink prepare(String tenantId, String key, FeedAccessRequest request) {
        FeedAccessLink existing = links.findByTenantIdAndRequestKey(tenantId, key).orElse(null);
        if (existing != null) {
            WarehouseApi.AccessRequest sent = JSON.readValue(existing.getRequestBody(),
                    WarehouseApi.AccessRequest.class);
            if (!sameRequest(sent, request)) {
                throw new BusinessException("This Idempotency-Key was already used for another request");
            }
            return existing;
        }
        Batch batch = batches.findById(request.batchId())
                .orElseThrow(() -> new BusinessException("Batch not found: " + request.batchId()));
        if (isFinished(batch)) {
            throw new BusinessException("This batch has finished, so it cannot ask for feed");
        }
        WarehouseApi.AccessRequest body = new WarehouseApi.AccessRequest(batch.getId(), batch.getName(),
                pondNames(batch), request.feedTypes(), request.expectedKgPerDay(), request.validFrom(),
                request.validTo());
        return links.saveAndFlush(FeedAccessLink.builder()
                .tenantId(tenantId)
                .companyId(TenantContext.getEffectiveFeedTenantId())
                .batchId(batch.getId())
                .requestKey(key)
                .requestBody(JSON.writeValueAsString(body))
                .createdAt(Instant.now())
                .build());
    }

    private static boolean sameRequest(WarehouseApi.AccessRequest sent, FeedAccessRequest request) {
        return Objects.equals(sent.batchId(), request.batchId())
                && Objects.equals(sent.feedTypes(), request.feedTypes())
                && sent.expectedKgPerDay() != null && request.expectedKgPerDay() != null
                && sent.expectedKgPerDay().compareTo(request.expectedKgPerDay()) == 0
                && Objects.equals(sent.validFrom(), request.validFrom())
                && Objects.equals(sent.validTo(), request.validTo());
    }

    /** The ponds the batch still has fish in, by name, sorted. */
    private List<String> pondNames(Batch batch) {
        List<String> pondIds = batch.getFishSeeds().stream()
                .filter(seed -> seed.getStatus() == null || !FINISHED_SEED.contains(seed.getStatus().toLowerCase()))
                .map(FishSeed::getPondId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return ponds.findAllById(pondIds).stream()
                .map(Pond::getName)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }

    // ---- The token ----

    /**
     * The feed token of the batch's latest answered request, collecting it on first use after approval. The
     * warehouse hands a token out once and collecting again replaces it, so only one caller collects at a time: it
     * claims the link for longer than a warehouse call can take, and the others wait for its token.
     *
     * @throws BusinessException if the batch has no answered request, it is closing, or the warehouse refuses
     */
    public String tokenFor(String batchId) {
        return drawRight(batchId).token();
    }

    /**
     * What a draw for the batch needs: the access it is drawn under and that access's token.
     *
     * @param accessId the warehouse's id of the batch's latest answered request
     * @param token    never logged or returned to a browser
     */
    public record DrawRight(String accessId, String token) {

        @Override
        public String toString() {
            return "DrawRight[accessId=" + accessId + ", token=***]";
        }
    }

    /**
     * As {@link #tokenFor}, with the access the token belongs to.
     *
     * @throws BusinessException if the batch has no answered request, it is closing, or the warehouse refuses
     */
    public DrawRight drawRight(String batchId) {
        if (!properties.isConfigured()) {
            throw new BusinessException("The feed warehouse is not in use");
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        replayUnanswered(tenantId, batchId, null);
        FeedAccessLink link = links.findFirstByTenantIdAndBatchIdAndAccessIdIsNotNullOrderByCreatedAtDesc(
                        tenantId, batchId)
                .orElseThrow(() -> new BusinessException("This batch has no access to warehouse feed. "
                        + "Request feed access first."));
        String linkId = link.getId();
        Duration callTime = properties.getConnectTimeout().plus(properties.getReadTimeout());
        // Whoever holds the claim is done within one call, so waiting longer than that cannot help
        Instant giveUpAt = Instant.now().plus(callTime).plus(TOKEN_WAIT_MARGIN);
        while (true) {
            FeedAccessLinkRepository.TokenState state = links.findTokenState(linkId)
                    .orElseThrow(() -> new BusinessException("This batch has no access to warehouse feed"));
            if (state.getCloseRequestedAt() != null || state.getClosedAt() != null) {
                throw new BusinessException("This batch's access to warehouse feed is closed");
            }
            if (state.getFeedToken() != null) {
                return new DrawRight(link.getAccessId(), state.getFeedToken());
            }
            Instant now = Instant.now();
            String claim = UUID.randomUUID().toString();
            // Longer than the call can take, so that the claim cannot run out while the call is still going
            if (links.claimToken(linkId, claim, now, now.plus(callTime).plus(TOKEN_WAIT_MARGIN)) == 1) {
                String collected;
                try {
                    collected = warehouse.collectToken(link.getAccessId());
                } catch (RuntimeException e) {
                    links.releaseClaim(linkId, claim);
                    throw e;
                }
                if (links.storeToken(linkId, claim, collected) == 1) {
                    log.info("A feed token was collected for access {} of batch {}", link.getAccessId(), batchId);
                    return new DrawRight(link.getAccessId(), collected);
                }
            }
            if (Instant.now().isAfter(giveUpAt)) {
                throw new RetryableException("The feed token is still being collected. Try again.");
            }
            pause();
        }
    }

    private static void pause() {
        try {
            Thread.sleep(TOKEN_POLL.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RetryableException("Interrupted while waiting for the feed token");
        }
    }

    // ---- Closing ----

    /**
     * When every seed of a batch is finished, its open requests are marked for closing; when a seed is active again
     * before they are closed, the mark is taken back. Runs in the transaction that changed the seeds, and never
     * calls the warehouse, so it cannot fail a harvest: {@link #closeMarked()} does the closing.
     */
    @EventListener
    public void onBatchSeedsChanged(BatchSeedsChangedEvent event) {
        if (!properties.isConfigured()) {
            return;
        }
        Batch batch = event.batch();
        boolean finished = isFinished(batch);
        Instant now = Instant.now();
        for (FeedAccessLink link : links.findByTenantIdAndBatchIdAndClosedAtIsNull(batch.getTenantId(),
                batch.getId())) {
            if (finished && link.getCloseRequestedAt() == null) {
                link.setCloseRequestedAt(now);
                links.save(link);
            } else if (!finished && link.getCloseRequestedAt() != null) {
                link.setCloseRequestedAt(null);
                links.save(link);
            }
        }
    }

    /**
     * Closes, with the api's own login, every marked access of every farm. Runs with no user signed in: each link
     * is handled under its own farm's tenant, so the tenant guard holds, and the context is cleared after each. A
     * failure is logged and left for the next run.
     *
     * @return how many were closed
     */
    public int closeMarked() {
        if (!properties.isConfigured()) {
            return 0;
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String outer = TenantContext.getTenantId();
        String outerParent = TenantContext.getParentTenantId();
        TenantContext.clear();
        int closed = 0;
        try {
            for (FeedAccessLink link : links.findDueForClosing()) {
                TenantContext.setTenantId(link.getTenantId());
                try {
                    if (closeOne(link)) {
                        closed++;
                    }
                } catch (RuntimeException e) {
                    log.warn("Access {} of batch {} could not be closed yet: {}", link.getAccessId(),
                            link.getBatchId(), e.getMessage());
                } finally {
                    TenantContext.clear();
                }
            }
        } finally {
            TenantContext.setTenantId(outer);
            TenantContext.setParentTenantId(outerParent);
        }
        return closed;
    }

    private boolean closeOne(FeedAccessLink due) {
        Boolean stillFinished = tx.execute(status -> batches.findById(due.getBatchId())
                .map(FeedAccessService::isFinished)
                // A deleted batch has ended too
                .orElse(true));
        if (!Boolean.TRUE.equals(stillFinished)) {
            tx.executeWithoutResult(status -> links.findById(due.getId()).ifPresent(link -> {
                link.setCloseRequestedAt(null);
                links.save(link);
            }));
            return false;
        }
        warehouse.systemCloseAccess(due.getCompanyId(), due.getAccessId());
        tx.executeWithoutResult(status -> links.findById(due.getId()).ifPresent(link -> {
            link.setClosedAt(Instant.now());
            link.setFeedToken(null);
            link.setTokenClaim(null);
            link.setTokenClaimedUntil(null);
            links.save(link);
        }));
        log.info("Access {} of finished batch {} was closed at the warehouse", due.getAccessId(), due.getBatchId());
        return true;
    }

    // ---- Helpers ----

    private static String requireTenant() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            throw new BusinessException("Tenant context is required");
        }
        return tenantId;
    }

    private static FeedAccessView view(WarehouseApi.Access access, FeedAccessLink link) {
        return new FeedAccessView(access.id(), access.batchId(), access.batchName(), access.pondNames(),
                access.requestedFeedTypes(), access.expectedKgPerDay(), access.requestedFrom(),
                access.requestedTo(), access.feedTypes(), access.maxKgPerDay(), access.validFrom(),
                access.validTo(), access.status(), access.expired(),
                link != null && link.getFeedToken() != null && link.getClosedAt() == null,
                link != null && link.getCloseRequestedAt() != null && link.getClosedAt() == null,
                access.createdAt(), access.decidedAt(), access.lateEntryUntil(), access.drawable(),
                access.changeable(), access.latestChange());
    }
}
