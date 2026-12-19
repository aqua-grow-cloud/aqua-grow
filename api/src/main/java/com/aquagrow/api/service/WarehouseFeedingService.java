package com.aquagrow.api.service;

import com.aquagrow.api.dto.BulkFeedLogRequest;
import com.aquagrow.api.dto.BulkFeedLogResponse;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.api.model.FeedDraw;
import com.aquagrow.api.model.FeedDraw.DrawState;
import com.aquagrow.api.model.FeedDraw.Operation;
import com.aquagrow.api.model.FeedLog;
import com.aquagrow.api.model.FeedLogIssue;
import com.aquagrow.api.model.FeedReturn;
import com.aquagrow.api.model.FeedReturn.ReturnState;
import com.aquagrow.api.repository.FeedDrawRepository;
import com.aquagrow.api.repository.FeedLogIssueRepository;
import com.aquagrow.api.repository.FeedLogRepository;
import com.aquagrow.api.repository.FeedReturnRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.warehouse.CompanyFeedStatusService;
import com.aquagrow.api.warehouse.WarehouseApi;
import com.aquagrow.api.warehouse.WarehouseCalls;
import com.aquagrow.api.warehouse.WarehouseClient;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.LockModeType;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Feed logs of a company that feeds from the warehouse: every feeding is drawn there first, and every edit or delete
 * draws or gives back the difference.
 * <p>
 * <b>Drawing.</b> A {@link FeedDraw} is committed as pending, with api's own warehouse key and the exact bytes, before
 * the warehouse is asked. A second transaction locks it, requires it still pending and not being cancelled, saves the
 * logs with their {@link FeedLogIssue}s and marks it done. A draw that stays pending (the warehouse did not answer,
 * the save failed or api stopped) is cancelled at the warehouse by {@link FeedDrawRecovery}, which also blocks a late
 * draw under its key. A refusal saves nothing.
 * <p>
 * <b>Giving back.</b> A {@link FeedReturn} is committed before it is sent and is finished by sending it again under
 * the same key with the same kg, by the user's retry or by {@link FeedDrawRecovery}. The feed log changes only once
 * every return of the change is done; a refusal leaves it as it was.
 * <p>
 * No database transaction or session is held while the warehouse is asked; every database step is a short
 * transaction of its own, with the tenant filter on and every query naming the tenant.
 */
@Service
@Slf4j
public class WarehouseFeedingService {

    /**
     * How long a warehouse key may still be sent again. The warehouse keeps keys 90 days; after that a resend would
     * be a new request, so a draw or return is never sent again this late.
     */
    public static final Duration KEY_LIFETIME = Duration.ofDays(89);

    static final String NOT_SAVED = "This feeding was not saved. Log it again.";
    static final String BEING_UNDONE = "This feeding could not be saved, so the feed drawn for it is being given back "
            + "to the warehouse. Log it again.";
    static final String SAVE_FAILED = "This feeding could not be saved. The feed drawn for it will be given back to "
            + "the warehouse.";
    static final String RETURN_PENDING = "The feed warehouse cannot be reached. The feed will be given back and the "
            + "feed log changed as soon as it answers.";
    static final String CHANGING = "This feed log is still being changed. Try again in a few minutes.";
    static final String KEY_REUSED = "This Idempotency-Key was already used for another request";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_KEY_LENGTH = 255;

    private final FeedLogRepository logs;
    private final FeedLogIssueRepository logIssues;
    private final FeedDrawRepository draws;
    private final FeedReturnRepository returns;
    private final FeedAccessService feedAccess;
    private final CompanyFeedStatusService companyStatus;
    private final WarehouseClient warehouse;
    private final EntityManager entityManager;
    private final EntityManagerFactory entityManagerFactory;
    private final TransactionTemplate tx;
    private final Duration recoveryAfter;

    public WarehouseFeedingService(FeedLogRepository logs, FeedLogIssueRepository logIssues, FeedDrawRepository draws,
                                   FeedReturnRepository returns, FeedAccessService feedAccess,
                                   CompanyFeedStatusService companyStatus, WarehouseClient warehouse,
                                   EntityManager entityManager, EntityManagerFactory entityManagerFactory,
                                   PlatformTransactionManager transactionManager,
                                   @Value("${warehouse.draw-recovery-after:PT5M}") Duration recoveryAfter) {
        this.logs = logs;
        this.logIssues = logIssues;
        this.draws = draws;
        this.returns = returns;
        this.feedAccess = feedAccess;
        this.companyStatus = companyStatus;
        this.warehouse = warehouse;
        this.entityManager = entityManager;
        this.entityManagerFactory = entityManagerFactory;
        this.tx = new TransactionTemplate(transactionManager);
        this.recoveryAfter = recoveryAfter;
    }

    /** What api was asked to log: the batch, the feed type and one line per feeding. */
    record CreateRequest(String batchId, String feedType, List<Line> lines) {
    }

    record Line(LocalDate date, String time, Double amount) {
    }

    /** What api was asked to change of a feed log, as the request had it. */
    record UpdateRequest(String feedLogId, String batchId, LocalDate date, String feedType, Double amount,
                         String time) {
    }

    record DeleteRequest(String feedLogId) {
    }

    /** Whether the signed-in account's company feeds from the warehouse. Call it with no session open. */
    public boolean isSwitchedOn() {
        return companyStatus.isSwitchedOn();
    }

    // ---- Logging feed ----

    public FeedLog create(FeedLog feedLog, String idempotencyKey) {
        if (feedLog == null || !StringUtils.hasText(feedLog.getBatchId()) || feedLog.getDate() == null
                || !StringUtils.hasText(feedLog.getFeedType()) || feedLog.getAmount() == null
                || !(feedLog.getAmount() > 0)) {
            throw new BusinessException("A batch, a date, a feed type and an amount above 0 are needed to draw feed");
        }
        CreateRequest request = new CreateRequest(feedLog.getBatchId(), feedLog.getFeedType(),
                List.of(new Line(feedLog.getDate(), feedLog.getTime(), feedLog.getAmount())));
        List<FeedLog> saved = draw(Operation.CREATE, idempotencyKey, request);
        if (saved.isEmpty()) {
            throw new BusinessException("The feed log of this feeding has since been deleted");
        }
        return saved.get(0);
    }

    /** All feedings in one draw: all are issued and logged, or none. */
    public BulkFeedLogResponse createBulk(BulkFeedLogRequest bulk, String idempotencyKey) {
        FeedService.validateBulkRequest(bulk);
        CreateRequest request = new CreateRequest(bulk.batchId(), bulk.feedType(), bulk.entries().stream()
                .map(entry -> new Line(entry.date(), entry.time(), entry.amount())).toList());
        List<FeedLog> saved = draw(Operation.BULK, idempotencyKey, request);
        double total = saved.stream().mapToDouble(FeedLog::getAmount).sum();
        return new BulkFeedLogResponse(saved.stream().map(FeedLog::getId).toList(), total,
                availableKg(bulk.feedType()));
    }

    private List<FeedLog> draw(Operation operation, String idempotencyKey, CreateRequest request) {
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        String key = key(idempotencyKey);
        String requestJson = JSON.writeValueAsString(request);
        List<WarehouseApi.DrawRequest.Line> lines = request.lines().stream()
                .map(line -> new WarehouseApi.DrawRequest.Line(line.date(), kg(line.amount()))).toList();

        Optional<FeedDraw> earlier = inTx(() -> draws.findByTenantIdAndIdemKey(tenantId, key));
        if (earlier.isPresent()) {
            return createdLogs(repeat(earlier.get(), operation, requestJson, created(request)));
        }
        FeedAccessService.DrawRight right = feedAccess.drawRight(request.batchId());
        String body = JSON.writeValueAsString(new WarehouseApi.DrawRequest(right.accessId(), request.feedType(),
                lines, List.of()));
        FeedDraw draw;
        try {
            draw = inTx(() -> draws.saveAndFlush(FeedDraw.builder()
                    .tenantId(tenantId)
                    .companyId(TenantContext.getEffectiveFeedTenantId())
                    .idemKey(key)
                    .operation(operation)
                    .request(requestJson)
                    .warehouseKey(UUID.randomUUID().toString())
                    .drawBody(body)
                    .sends(1)
                    .state(DrawState.PENDING)
                    .createdAt(Instant.now())
                    .build()));
        } catch (DataIntegrityViolationException sameKeyAtOnce) {
            // Another request with this key stored its draw first: this one is a repeat of it
            FeedDraw first = inTx(() -> draws.findByTenantIdAndIdemKey(tenantId, key)).orElseThrow();
            return createdLogs(repeat(first, operation, requestJson, created(request)));
        }
        return createdLogs(send(draw, right.token(), created(request)));
    }

    /** Saves one log per line, each with the issue drawn for that line: the warehouse answers in line order. */
    private Applier created(CreateRequest request) {
        return (draw, result) -> {
            if (result.issues().size() != request.lines().size()) {
                throw new IllegalStateException("The warehouse issued " + result.issues().size() + " issues for "
                        + request.lines().size() + " feedings");
            }
            String accessId = JSON.readValue(draw.getDrawBody(), WarehouseApi.DrawRequest.class).accessId();
            List<String> ids = new ArrayList<>();
            for (int i = 0; i < request.lines().size(); i++) {
                Line line = request.lines().get(i);
                WarehouseApi.DrawResult.Issued issued = result.issues().get(i);
                FeedLog saved = logs.save(FeedLog.builder()
                        .tenantId(draw.getTenantId())
                        .batchId(request.batchId())
                        .feedType(request.feedType())
                        .date(line.date())
                        .time(line.time())
                        .amount(line.amount())
                        .build());
                link(saved.getId(), issued, accessId);
                ids.add(saved.getId());
            }
            draw.setResultLogIds(String.join(",", ids));
            log.info("Drew {} feedings of {} for batch {} (account {}, company {}) under warehouse key {}",
                    ids.size(), request.feedType(), request.batchId(), draw.getTenantId(), draw.getCompanyId(),
                    draw.getWarehouseKey());
        };
    }

    private List<FeedLog> createdLogs(FeedDraw done) {
        List<String> ids = Arrays.asList(done.getResultLogIds().split(","));
        Map<String, FeedLog> byId = inTx(() -> logs.findAllById(ids)).stream()
                .collect(Collectors.toMap(FeedLog::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    // ---- Editing ----

    /**
     * Less feed on the same batch, date and feed type gives the difference back. Any other change of the amount,
     * date, feed type or batch draws the log anew, replacing its issues of the same access; issues of an older
     * access are given back once the new draw is saved. A log with no issue is changed here only.
     */
    public FeedLog update(String id, FeedLog updated, String idempotencyKey) {
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        String key = key(idempotencyKey);
        UpdateRequest request = new UpdateRequest(id, updated.getBatchId(), updated.getDate(), updated.getFeedType(),
                updated.getAmount(), updated.getTime());
        String requestJson = JSON.writeValueAsString(request);

        Optional<FeedDraw> earlier = inTx(() -> draws.findByTenantIdAndIdemKey(tenantId, key));
        if (earlier.isPresent()) {
            repeat(earlier.get(), Operation.UPDATE, requestJson, redrawn(request));
            return requireLogNow(id);
        }
        Snapshot before = inTx(() -> snapshot(tenantId, id));
        FeedLog current = before.log();
        if (before.links().isEmpty()) {
            return inTx(() -> {
                FeedLog locked = lockLog(id);
                requireNoPendingChange(tenantId, id);
                // As FeedService has always edited a log, without moving any stock: it has no warehouse issue
                applyFields(locked, request);
                return logs.save(locked);
            });
        }
        String batchId = request.batchId() != null ? request.batchId() : current.getBatchId();
        LocalDate date = request.date() != null ? request.date() : current.getDate();
        if (!StringUtils.hasText(request.feedType()) || request.amount() == null || !(request.amount() > 0)) {
            throw new BusinessException("Feed drawn from the warehouse needs a feed type and an amount above 0. "
                    + "Delete the feed log to give its feed back.");
        }
        BigDecimal newKg = kg(request.amount());
        BigDecimal held = held(before.links());
        boolean sameDraw = batchId.equals(current.getBatchId()) && date.equals(current.getDate())
                && sameFeedType(request.feedType(), current.getFeedType());

        if (sameDraw && newKg.compareTo(held) == 0) {
            return inTx(() -> {
                FeedLog locked = lockLog(id);
                requireNoPendingChange(tenantId, id);
                requireUnchanged(tenantId, id, before.links());
                applyFields(locked, request);
                return logs.save(locked);
            });
        }
        if (sameDraw && newKg.compareTo(held) < 0) {
            FeedDraw change = recordReturns(tenantId, key, Operation.UPDATE, requestJson, id, before.links(),
                    giveBack(before.links(), held.subtract(newKg)));
            sendReturns(change.getId(), false);
            return requireLogNow(id);
        }

        FeedAccessService.DrawRight right = feedAccess.drawRight(batchId);
        List<String> replaced = before.links().stream().filter(link -> link.getAccessId().equals(right.accessId()))
                .map(FeedLogIssue::getIssueId).toList();
        String body = JSON.writeValueAsString(new WarehouseApi.DrawRequest(right.accessId(), request.feedType(),
                List.of(new WarehouseApi.DrawRequest.Line(date, newKg)), replaced));
        FeedDraw draw;
        try {
            draw = inTx(() -> {
                lockLog(id);
                requireNewKey(tenantId, key);
                requireNoPendingChange(tenantId, id);
                requireUnchanged(tenantId, id, before.links());
                return draws.saveAndFlush(FeedDraw.builder()
                        .tenantId(tenantId)
                        .companyId(TenantContext.getEffectiveFeedTenantId())
                        .idemKey(key)
                        .operation(Operation.UPDATE)
                        .request(requestJson)
                        .feedLogId(id)
                        .warehouseKey(UUID.randomUUID().toString())
                        .drawBody(body)
                        .sends(1)
                        .state(DrawState.PENDING)
                        .createdAt(Instant.now())
                        .build());
            });
        } catch (DataIntegrityViolationException | SameKey sameKeyAtOnce) {
            FeedDraw first = inTx(() -> draws.findByTenantIdAndIdemKey(tenantId, key)).orElseThrow();
            repeat(first, Operation.UPDATE, requestJson, redrawn(request));
            return requireLogNow(id);
        }
        FeedDraw done = send(draw, right.token(), redrawn(request));
        finishFollowUps(done);
        return requireLogNow(id);
    }

    /**
     * Saves an edit drawn anew: the log takes the new values and the new issue; the issues the draw replaced are
     * dropped, and the issues of older accesses are recorded to be given back.
     */
    private Applier redrawn(UpdateRequest request) {
        return (draw, result) -> {
            if (result.issues().size() != 1) {
                throw new IllegalStateException("The warehouse issued " + result.issues().size()
                        + " issues for one feeding");
            }
            WarehouseApi.DrawRequest sent = JSON.readValue(draw.getDrawBody(), WarehouseApi.DrawRequest.class);
            Set<String> replaced = Set.copyOf(sent.replacesIssueIds());
            FeedLog feedLog = lockLog(draw.getFeedLogId());
            for (FeedLogIssue link : logIssues.findByTenantIdAndFeedLogIdOrderByCreatedAtAscIdAsc(
                    draw.getTenantId(), feedLog.getId())) {
                if (replaced.contains(link.getIssueId())) {
                    logIssues.delete(link);
                } else {
                    returns.save(newReturn(draw, link, link.getKg()));
                }
            }
            logIssues.flush();
            link(feedLog.getId(), result.issues().get(0), sent.accessId());
            applyFields(feedLog, request);
            logs.save(feedLog);
            draw.setResultLogIds(feedLog.getId());
            log.info("Feed log {} drawn anew under warehouse key {}, replacing {}", feedLog.getId(),
                    draw.getWarehouseKey(), replaced);
        };
    }

    /** Gives back what older accesses still hold of an edited log. The edit is saved whatever happens here. */
    private void finishFollowUps(FeedDraw done) {
        try {
            sendReturns(done.getId(), false);
        } catch (RuntimeException e) {
            log.warn("Feed of an older access behind feed log {} could not be given back yet; it will be retried: "
                    + "{}", done.getFeedLogId(), e.getMessage());
        }
    }

    // ---- Deleting ----

    /** Gives back every issue of the log, then deletes it. A log with no issue is deleted here only. */
    public void delete(String id, String idempotencyKey) {
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        String key = key(idempotencyKey);
        String requestJson = JSON.writeValueAsString(new DeleteRequest(id));

        Optional<FeedDraw> earlier = inTx(() -> draws.findByTenantIdAndIdemKey(tenantId, key));
        if (earlier.isPresent()) {
            repeat(earlier.get(), Operation.DELETE, requestJson, null);
            return;
        }
        Snapshot before = inTx(() -> snapshot(tenantId, id));
        if (before.links().isEmpty()) {
            inTx(() -> {
                FeedLog locked = lockLog(id);
                requireNoPendingChange(tenantId, id);
                logs.delete(locked);
                return null;
            });
            return;
        }
        FeedDraw change = recordReturns(tenantId, key, Operation.DELETE, requestJson, id, before.links(),
                before.links().stream().map(link -> new Give(link, link.getKg())).toList());
        sendReturns(change.getId(), false);
    }

    // ---- Drawing: send, save, refuse ----

    /** Saves what a draw issued, inside the transaction that holds the draw's lock. */
    @FunctionalInterface
    private interface Applier {
        void apply(FeedDraw lockedDraw, WarehouseApi.DrawResult result);
    }

    /**
     * Sends the stored draw, then saves it. A decision of the warehouse undoes it here; any other failure leaves it
     * pending, for a retry under the same key or for recovery.
     *
     * @return the draw, done
     */
    private FeedDraw send(FeedDraw draw, String token, Applier applier) {
        WarehouseApi.DrawResult result;
        try {
            result = warehouse.draw(draw.getWarehouseKey(), token, draw.getDrawBody());
        } catch (WarehouseRefusalException refused) {
            if (refused.isDecision()) {
                FeedDraw after = refused(draw.getId(), refused.getMessage());
                if (after.getState() == DrawState.DONE) {
                    return after;
                }
            }
            throw refused;
        }
        return complete(draw.getId(), result, applier);
    }

    private FeedDraw complete(String drawId, WarehouseApi.DrawResult result, Applier applier) {
        String tenantId = requireTenant();
        try {
            return inTx(() -> {
                FeedDraw locked = draws.lock(tenantId, drawId).orElseThrow(() -> new BusinessException(NOT_SAVED));
                if (locked.getState() == DrawState.DONE) {
                    return locked;
                }
                if (locked.getState() == DrawState.UNDONE || locked.getCancelRequestedAt() != null) {
                    throw new BusinessException(BEING_UNDONE);
                }
                applier.apply(locked, result);
                locked.setState(DrawState.DONE);
                locked.setFinishedAt(Instant.now());
                return draws.save(locked);
            });
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Feed drawn under warehouse key of draw {} could not be recorded; recovery will give it back",
                    drawId, e);
            throw new BusinessException(SAVE_FAILED);
        }
    }

    /**
     * The warehouse refused the draw, and keeps nothing of a refusal. If it was sent only once, nothing was drawn
     * and it is undone here. If it was sent again meanwhile, that send may still issue feed, so the key is cancelled
     * at the warehouse, now or by recovery, before it counts as undone.
     */
    private FeedDraw refused(String drawId, String message) {
        String tenantId = requireTenant();
        FeedDraw after = inTx(() -> {
            FeedDraw locked = draws.lock(tenantId, drawId).orElseThrow();
            if (locked.getState() != DrawState.PENDING) {
                return locked;
            }
            locked.setMessage(message);
            if (locked.getSends() <= 1 && locked.getCancelRequestedAt() == null) {
                locked.setState(DrawState.UNDONE);
                locked.setFinishedAt(Instant.now());
            } else if (locked.getCancelRequestedAt() == null) {
                locked.setCancelRequestedAt(Instant.now());
            }
            return draws.save(locked);
        });
        if (after.getState() == DrawState.PENDING) {
            cancel(after);
        }
        return after;
    }

    /**
     * A repeat of a request under its key: a done one is answered again, an undone one is refused, and a pending
     * one is taken up again where it stopped.
     */
    private FeedDraw repeat(FeedDraw earlier, Operation operation, String requestJson, Applier applier) {
        if (earlier.getOperation() != operation || !earlier.getRequest().equals(requestJson)) {
            throw new BusinessException(KEY_REUSED);
        }
        if (earlier.getState() == DrawState.DONE) {
            return earlier;
        }
        if (earlier.getState() == DrawState.UNDONE) {
            throw new BusinessException(earlier.getMessage() != null ? earlier.getMessage() : NOT_SAVED);
        }
        if (earlier.getWarehouseKey() == null) {
            return sendReturns(earlier.getId(), false);
        }
        return resend(earlier, applier);
    }

    /**
     * Sends a pending draw again, with the very same key and bytes, if it is recent enough that recovery has not
     * taken it: the warehouse then answers with what it issued the first time, or issues it now.
     */
    private FeedDraw resend(FeedDraw earlier, Applier applier) {
        String tenantId = requireTenant();
        String batchId = earlier.getOperation() == Operation.UPDATE
                ? batchOfUpdate(earlier)
                : JSON.readValue(earlier.getRequest(), CreateRequest.class).batchId();
        FeedAccessService.DrawRight right = feedAccess.drawRight(batchId);
        FeedDraw claimed = inTx(() -> {
            FeedDraw locked = draws.lock(tenantId, earlier.getId()).orElseThrow();
            if (locked.getState() == DrawState.DONE) {
                return locked;
            }
            if (locked.getState() == DrawState.UNDONE) {
                throw new BusinessException(locked.getMessage() != null ? locked.getMessage() : NOT_SAVED);
            }
            if (locked.getCancelRequestedAt() != null
                    || locked.getCreatedAt().isBefore(Instant.now().minus(recoveryAfter))) {
                throw new BusinessException(BEING_UNDONE);
            }
            locked.setSends(locked.getSends() + 1);
            return draws.save(locked);
        });
        if (claimed.getState() == DrawState.DONE) {
            return claimed;
        }
        FeedDraw done = send(claimed, right.token(), applier);
        if (done.getOperation() == Operation.UPDATE) {
            finishFollowUps(done);
        }
        return done;
    }

    private String batchOfUpdate(FeedDraw draw) {
        UpdateRequest request = JSON.readValue(draw.getRequest(), UpdateRequest.class);
        if (request.batchId() != null) {
            return request.batchId();
        }
        return requireLogNow(draw.getFeedLogId()).getBatchId();
    }

    // ---- Undoing (recovery) ----

    /**
     * Cancels a pending draw at the warehouse with api's own login, which returns all it issued and restores what it
     * replaced, and blocks a late draw under its key. Called by recovery, under the draw's tenant.
     *
     * @return whether it is undone now
     */
    public boolean undo(String drawId) {
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        FeedDraw claimed = inTx(() -> draws.lock(tenantId, drawId)
                .filter(locked -> locked.getState() == DrawState.PENDING)
                .map(locked -> {
                    if (locked.getCancelRequestedAt() == null) {
                        locked.setCancelRequestedAt(Instant.now());
                    }
                    return draws.save(locked);
                })
                .orElse(null));
        return claimed != null && cancel(claimed);
    }

    /** Cancels the draw's key at the warehouse and marks it undone. On any failure it stays pending, flagged. */
    private boolean cancel(FeedDraw draw) {
        String tenantId = draw.getTenantId();
        WarehouseApi.DrawResult cancelled;
        try {
            cancelled = warehouse.systemCancelDraw(draw.getCompanyId(), draw.getWarehouseKey());
        } catch (RuntimeException e) {
            boolean refused = e instanceof WarehouseRefusalException;
            if (refused) {
                log.error("The warehouse refused to cancel draw {} of account {} (warehouse key {}): {}. It stays "
                        + "pending and is tried again; it needs looking at.", draw.getId(), tenantId,
                        draw.getWarehouseKey(), e.getMessage());
            } else {
                log.warn("Draw {} of account {} could not be cancelled yet: {}", draw.getId(), tenantId,
                        e.getMessage());
            }
            inTx(() -> draws.lock(tenantId, draw.getId()).map(locked -> {
                locked.setRecoveryError((refused ? "Refused by the warehouse: " : "") + e.getMessage());
                locked.setRecoveryAttempts(locked.getRecoveryAttempts() + 1);
                return draws.save(locked);
            }).orElse(null));
            return false;
        }
        inTx(() -> draws.lock(tenantId, draw.getId()).filter(locked -> locked.getState() == DrawState.PENDING)
                .map(locked -> {
                    locked.setState(DrawState.UNDONE);
                    locked.setRecoveryError(null);
                    locked.setFinishedAt(Instant.now());
                    if (locked.getMessage() == null) {
                        locked.setMessage(NOT_SAVED);
                    }
                    return draws.save(locked);
                }).orElse(null));
        log.info("Draw {} of account {} was cancelled at the warehouse: {} issues given back", draw.getId(),
                tenantId, cancelled.issues().size());
        return true;
    }

    // ---- Giving back ----

    private record Give(FeedLogIssue link, BigDecimal kg) {
    }

    /** Takes {@code kg} from the log's latest issues first. */
    private static List<Give> giveBack(List<FeedLogIssue> links, BigDecimal kg) {
        List<Give> gives = new ArrayList<>();
        BigDecimal left = kg;
        List<FeedLogIssue> latestFirst = new ArrayList<>(links);
        Collections.reverse(latestFirst);
        for (FeedLogIssue link : latestFirst) {
            if (left.signum() <= 0) {
                break;
            }
            BigDecimal take = link.getKg().min(left);
            gives.add(new Give(link, take));
            left = left.subtract(take);
        }
        return gives;
    }

    /** Commits the change and its returns before any is sent, so that they can always be finished. */
    private FeedDraw recordReturns(String tenantId, String key, Operation operation, String requestJson, String logId,
                                   List<FeedLogIssue> links, List<Give> gives) {
        try {
            return inTx(() -> {
                lockLog(logId);
                requireNewKey(tenantId, key);
                requireNoPendingChange(tenantId, logId);
                requireUnchanged(tenantId, logId, links);
                FeedDraw change = draws.saveAndFlush(FeedDraw.builder()
                        .tenantId(tenantId)
                        .companyId(TenantContext.getEffectiveFeedTenantId())
                        .idemKey(key)
                        .operation(operation)
                        .request(requestJson)
                        .feedLogId(logId)
                        .state(DrawState.PENDING)
                        .createdAt(Instant.now())
                        .build());
                for (Give give : gives) {
                    returns.save(newReturn(change, give.link(), give.kg()));
                }
                return change;
            });
        } catch (DataIntegrityViolationException | SameKey sameKeyAtOnce) {
            FeedDraw first = inTx(() -> draws.findByTenantIdAndIdemKey(tenantId, key)).orElseThrow();
            return repeat(first, operation, requestJson, null);
        }
    }

    private static FeedReturn newReturn(FeedDraw change, FeedLogIssue link, BigDecimal kg) {
        return FeedReturn.builder()
                .tenantId(change.getTenantId())
                .companyId(change.getCompanyId())
                .drawId(change.getId())
                .feedLogId(link.getFeedLogId())
                .issueId(link.getIssueId())
                .returnKey(UUID.randomUUID().toString())
                .kg(kg.setScale(3))
                .state(ReturnState.PENDING)
                .createdAt(Instant.now())
                .build();
    }

    /**
     * Sends every pending return of a change, each under its own key with its own kg. A decision of the warehouse
     * refuses the change and leaves the feed log as it was; no answer leaves the return pending, to be sent again.
     *
     * @param asSystem with api's own login (recovery), or with the signed-in user's
     * @return the change as it stands after
     */
    private FeedDraw sendReturns(String changeId, boolean asSystem) {
        String tenantId = requireTenant();
        List<FeedReturn> pending = inTx(() -> returns.findByTenantIdAndDrawIdOrderByCreatedAtAscIdAsc(tenantId,
                changeId)).stream().filter(give -> give.getState() == ReturnState.PENDING).toList();
        for (FeedReturn give : pending) {
            if (give.getCreatedAt().isBefore(Instant.now().minus(KEY_LIFETIME))) {
                throw new BusinessException("This change is too old to be sent to the warehouse again. Ask the "
                        + "warehouse operator to check feed issue " + give.getIssueId() + ".");
            }
            sendReturn(give, asSystem);
        }
        FeedDraw change = inTx(() -> draws.findById(changeId)).orElseThrow();
        if (change.getState() == DrawState.UNDONE) {
            throw new BusinessException(change.getMessage() != null ? change.getMessage() : NOT_SAVED);
        }
        return change;
    }

    private void sendReturn(FeedReturn give, boolean asSystem) {
        try {
            if (asSystem) {
                warehouse.systemReturn(give.getReturnKey(), give.getCompanyId(), give.getIssueId(), give.getKg());
            } else {
                warehouse.returnFeed(give.getReturnKey(), give.getIssueId(), give.getKg());
            }
        } catch (WarehouseRefusalException refused) {
            if (refused.isDecision()) {
                returnRefused(give.getId(), refused.getMessage());
            }
            throw refused;
        } catch (WarehouseUnavailableException unavailable) {
            throw new BusinessException(RETURN_PENDING, unavailable);
        }
        returnDone(give.getId());
    }

    /**
     * Sends a pending return again with api's own login, under its key with its kg, and finishes its change.
     * Called by recovery, under the return's tenant.
     *
     * @return whether the warehouse answered it
     */
    public boolean resendReturn(String returnId) {
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String tenantId = requireTenant();
        FeedReturn give = inTx(() -> returns.findById(returnId)).orElse(null);
        if (give == null || give.getState() != ReturnState.PENDING || !tenantId.equals(give.getTenantId())) {
            return false;
        }
        try {
            sendReturn(give, true);
            return true;
        } catch (RuntimeException e) {
            FeedReturn after = inTx(() -> returns.findById(returnId)).orElseThrow();
            if (after.getState() == ReturnState.PENDING) {
                log.warn("Return {} of feed issue {} (account {}) could not be sent yet: {}", returnId,
                        give.getIssueId(), tenantId, e.getMessage());
                inTx(() -> returns.lock(tenantId, returnId).map(locked -> {
                    locked.setRecoveryError(e.getMessage());
                    locked.setRecoveryAttempts(locked.getRecoveryAttempts() + 1);
                    return returns.save(locked);
                }).orElse(null));
            }
            return after.getState() != ReturnState.PENDING;
        }
    }

    /** The warehouse took the feed back: the log holds that much less, and the change is finished if it can be. */
    private void returnDone(String returnId) {
        String tenantId = requireTenant();
        inTx(() -> {
            FeedReturn locked = returns.lock(tenantId, returnId).orElseThrow();
            if (locked.getState() != ReturnState.PENDING) {
                return null;
            }
            locked.setState(ReturnState.DONE);
            locked.setRecoveryError(null);
            locked.setFinishedAt(Instant.now());
            returns.save(locked);
            logIssues.findByTenantIdAndIssueId(tenantId, locked.getIssueId()).ifPresent(link -> {
                BigDecimal left = link.getKg().subtract(locked.getKg());
                if (left.signum() <= 0) {
                    logIssues.delete(link);
                } else {
                    link.setKg(left);
                    logIssues.save(link);
                }
            });
            logIssues.flush();
            finishIfComplete(tenantId, locked.getDrawId());
            return null;
        });
    }

    /** Once every return of a pending edit or delete is done, the log is changed or deleted. */
    private void finishIfComplete(String tenantId, String changeId) {
        FeedDraw change = draws.lock(tenantId, changeId).orElseThrow();
        if (change.getState() != DrawState.PENDING || change.getWarehouseKey() != null) {
            return;
        }
        boolean allDone = returns.findByTenantIdAndDrawIdOrderByCreatedAtAscIdAsc(tenantId, changeId).stream()
                .allMatch(give -> give.getState() == ReturnState.DONE);
        if (!allDone) {
            return;
        }
        FeedLog feedLog = entityManager.find(FeedLog.class, change.getFeedLogId(), LockModeType.PESSIMISTIC_WRITE);
        if (feedLog != null) {
            if (change.getOperation() == Operation.DELETE) {
                logIssues.deleteAll(logIssues.findByTenantIdAndFeedLogIdOrderByCreatedAtAscIdAsc(tenantId,
                        feedLog.getId()));
                logs.delete(feedLog);
            } else {
                applyFields(feedLog, JSON.readValue(change.getRequest(), UpdateRequest.class));
                logs.save(feedLog);
            }
        }
        change.setResultLogIds(change.getFeedLogId());
        change.setState(DrawState.DONE);
        change.setFinishedAt(Instant.now());
        draws.save(change);
        log.info("{} of feed log {} finished after giving feed back", change.getOperation(), change.getFeedLogId());
    }

    /** The warehouse will not take the feed back: the change is undone and the log stays as it is. */
    private void returnRefused(String returnId, String message) {
        String tenantId = requireTenant();
        inTx(() -> {
            FeedReturn locked = returns.lock(tenantId, returnId).orElseThrow();
            if (locked.getState() != ReturnState.PENDING) {
                return null;
            }
            locked.setState(ReturnState.REFUSED);
            locked.setMessage(message);
            locked.setFinishedAt(Instant.now());
            returns.save(locked);
            draws.lock(tenantId, locked.getDrawId())
                    .filter(change -> change.getState() == DrawState.PENDING)
                    .ifPresent(change -> {
                        change.setState(DrawState.UNDONE);
                        change.setMessage(message);
                        change.setFinishedAt(Instant.now());
                        draws.save(change);
                    });
            log.warn("The warehouse refused to take back {} kg of issue {} (account {}): {}", locked.getKg(),
                    locked.getIssueId(), tenantId, message);
            return null;
        });
    }

    // ---- Helpers ----

    private record Snapshot(FeedLog log, List<FeedLogIssue> links) {
    }

    private Snapshot snapshot(String tenantId, String id) {
        FeedLog feedLog = logs.findById(id).orElseThrow(() -> new BusinessException("Feed log not found: " + id));
        return new Snapshot(feedLog, logIssues.findByTenantIdAndFeedLogIdOrderByCreatedAtAscIdAsc(tenantId, id));
    }

    /** The log, locked until the transaction ends. {@code find} applies the tenant guard. */
    private FeedLog lockLog(String id) {
        FeedLog feedLog = entityManager.find(FeedLog.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (feedLog == null) {
            throw new BusinessException("Feed log not found: " + id);
        }
        return feedLog;
    }

    private FeedLog requireLogNow(String id) {
        return inTx(() -> logs.findById(id)).orElseThrow(() -> new BusinessException("Feed log not found: " + id));
    }

    /** Another request with the same key changed the log first: this one is a repeat of it. */
    private static final class SameKey extends RuntimeException {
        SameKey() {
            super(null, null, false, false);
        }
    }

    /**
     * Checked once the log is locked: a request with the same key that held the lock first has committed by now,
     * and this one is a repeat of it, not a second change.
     */
    private void requireNewKey(String tenantId, String key) {
        if (draws.findByTenantIdAndIdemKey(tenantId, key).isPresent()) {
            throw new SameKey();
        }
    }

    private void requireNoPendingChange(String tenantId, String logId) {
        if (draws.existsByTenantIdAndFeedLogIdAndState(tenantId, logId, DrawState.PENDING)
                || returns.existsByTenantIdAndFeedLogIdAndState(tenantId, logId, ReturnState.PENDING)) {
            throw new BusinessException(CHANGING);
        }
    }

    /** The issues behind the log are still those the change was planned on. */
    private void requireUnchanged(String tenantId, String logId, List<FeedLogIssue> planned) {
        List<String> now = logIssues.findByTenantIdAndFeedLogIdOrderByCreatedAtAscIdAsc(tenantId, logId).stream()
                .map(link -> link.getIssueId() + "=" + link.getKg().stripTrailingZeros().toPlainString()).toList();
        List<String> then = planned.stream()
                .map(link -> link.getIssueId() + "=" + link.getKg().stripTrailingZeros().toPlainString()).toList();
        if (!now.equals(then)) {
            throw new BusinessException("This feed log was changed meanwhile. Try again.");
        }
    }

    private void link(String feedLogId, WarehouseApi.DrawResult.Issued issued, String accessId) {
        logIssues.save(FeedLogIssue.builder()
                .tenantId(TenantContext.getTenantId())
                .feedLogId(feedLogId)
                .issueId(issued.issueId())
                .accessId(accessId)
                .kg(issued.kg().setScale(3))
                .createdAt(Instant.now())
                .build());
    }

    private static BigDecimal held(List<FeedLogIssue> links) {
        return links.stream().map(FeedLogIssue::getKg).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** The edit's values on a log drawn from the warehouse: everything given is taken. */
    private static void applyFields(FeedLog feedLog, UpdateRequest request) {
        if (request.batchId() != null) {
            feedLog.setBatchId(request.batchId());
        }
        if (request.date() != null) {
            feedLog.setDate(request.date());
        }
        feedLog.setFeedType(request.feedType());
        feedLog.setAmount(request.amount());
        if (request.time() != null) {
            feedLog.setTime(request.time());
        }
    }

    private static boolean sameFeedType(String a, String b) {
        return a != null && b != null && a.trim().toLowerCase(Locale.ROOT).equals(b.trim().toLowerCase(Locale.ROOT));
    }

    /** Kilograms as the warehouse takes them: at most three decimals. */
    static BigDecimal kg(Double amount) {
        if (amount == null || !(amount > 0) || amount.isInfinite()) {
            throw new BusinessException("Every feeding needs an amount greater than 0");
        }
        BigDecimal kg = BigDecimal.valueOf(amount);
        if (kg.stripTrailingZeros().scale() > 3) {
            throw new BusinessException("Feed is drawn in kg with at most 3 decimals: " + amount);
        }
        return kg.setScale(3);
    }

    private double availableKg(String feedType) {
        try {
            return warehouse.availability().stream()
                    .filter(available -> sameFeedType(available.feedType(), feedType))
                    .findFirst()
                    .map(available -> available.availableKg().doubleValue())
                    .orElse(0.0);
        } catch (BusinessException e) {
            log.info("What is left of {} could not be read from the warehouse: {}", feedType, e.getMessage());
            return 0.0;
        }
    }

    private static String key(String idempotencyKey) {
        if (!StringUtils.hasText(idempotencyKey)) {
            return UUID.randomUUID().toString();
        }
        String key = idempotencyKey.trim();
        if (key.length() > MAX_KEY_LENGTH) {
            throw new BusinessException("The Idempotency-Key can have at most " + MAX_KEY_LENGTH + " characters");
        }
        return key;
    }

    private static String requireTenant() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            throw new BusinessException("Tenant context is required");
        }
        return tenantId;
    }

    /** A short transaction of its own, with the tenant filter on for the current tenant. */
    private <T> T inTx(Supplier<T> work) {
        return tx.execute(status -> {
            String tenantId = TenantContext.getTenantId();
            if (tenantId != null) {
                entityManager.unwrap(Session.class).enableFilter("tenantFilter").setParameter("tenantId", tenantId);
            }
            return work.get();
        });
    }
}
