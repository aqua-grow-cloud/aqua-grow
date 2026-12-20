package com.aquagrow.api.service;

import com.aquagrow.api.model.FeedDraw;
import com.aquagrow.api.model.FeedReturn;
import com.aquagrow.api.repository.FeedDrawRepository;
import com.aquagrow.api.repository.FeedReturnRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.warehouse.WarehouseCalls;
import com.aquagrow.api.warehouse.WarehouseProperties;
import jakarta.persistence.EntityManagerFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Finishes what a request left halfway, for every farm, with api's own warehouse login:
 * <ul>
 *   <li>a draw still pending after {@code warehouse.draw-recovery-after} (5 minutes) is cancelled at the warehouse,
 *   which gives back all it issued, restores what it replaced and blocks a late draw under its key. A cancel the
 *   warehouse refuses keeps the draw pending, with the reason, and is tried again on every run;</li>
 *   <li>a return still pending after that time is sent again under its key with its kg, and its edit or delete is
 *   finished.</li>
 * </ul>
 * Nothing older than {@link WarehouseFeedingService#KEY_LIFETIME} is sent again: the warehouse no longer knows the
 * key, so it would be a new request. Such rows are flagged once instead.
 * <p>
 * Runs with no user signed in. Each row is handled under its own farm's tenant, so the tenant guard holds, and the
 * context is cleared after each. Does nothing when the warehouse is not in use.
 */
@Component
@Slf4j
public class FeedDrawRecovery {

    private final FeedDrawRepository draws;
    private final FeedReturnRepository returns;
    private final WarehouseFeedingService feeding;
    private final WarehouseProperties properties;
    private final EntityManagerFactory entityManagerFactory;
    private final TransactionTemplate tx;
    private final Duration recoveryAfter;

    public FeedDrawRecovery(FeedDrawRepository draws, FeedReturnRepository returns, WarehouseFeedingService feeding,
                            WarehouseProperties properties, EntityManagerFactory entityManagerFactory,
                            PlatformTransactionManager transactionManager,
                            @Value("${warehouse.draw-recovery-after:PT5M}") Duration recoveryAfter) {
        this.draws = draws;
        this.returns = returns;
        this.feeding = feeding;
        this.properties = properties;
        this.entityManagerFactory = entityManagerFactory;
        this.tx = new TransactionTemplate(transactionManager);
        this.recoveryAfter = recoveryAfter;
    }

    /** @param undone draws cancelled, @param returned returns the warehouse answered */
    public record Result(int undone, int returned) {
    }

    @Scheduled(initialDelayString = "${warehouse.draw-recovery-delay:PT1M}",
            fixedDelayString = "${warehouse.draw-recovery-delay:PT1M}")
    public void recoverOnSchedule() {
        recover();
    }

    public Result recover() {
        if (!properties.isConfigured()) {
            return new Result(0, 0);
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        String outer = TenantContext.getTenantId();
        String outerParent = TenantContext.getParentTenantId();
        TenantContext.clear();
        try {
            Instant now = Instant.now();
            Instant cutoff = now.minus(recoveryAfter);
            Instant oldest = now.minus(WarehouseFeedingService.KEY_LIFETIME);
            flagExpired(oldest);
            int undone = forEach(tx.execute(status -> draws.findStuck(cutoff, oldest)), FeedDraw::getTenantId,
                    draw -> feeding.undo(draw.getId()));
            int returned = forEach(tx.execute(status -> returns.findStuck(cutoff, oldest)), FeedReturn::getTenantId,
                    give -> feeding.resendReturn(give.getId()));
            if (undone > 0 || returned > 0) {
                log.info("Feed recovery: {} draws undone, {} returns finished", undone, returned);
            }
            return new Result(undone, returned);
        } finally {
            TenantContext.setTenantId(outer);
            TenantContext.setParentTenantId(outerParent);
        }
    }

    private static <T> int forEach(List<T> rows, Function<T, String> tenantOf, Predicate<T> handle) {
        int done = 0;
        for (T row : rows) {
            TenantContext.setTenantId(tenantOf.apply(row));
            try {
                if (handle.test(row)) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.warn("Feed recovery could not finish {}: {}", row, e.getMessage());
            } finally {
                TenantContext.clear();
            }
        }
        return done;
    }

    /** Pending past the warehouse's key lifetime: never sent again, but marked so that someone looks. */
    private void flagExpired(Instant oldest) {
        String reason = "Pending longer than the warehouse keeps its keys; not sent again. Check it with the "
                + "warehouse operator.";
        Consumer<String> flagged = what -> log.error("Feed recovery: {} {}", what, reason);
        tx.executeWithoutResult(status -> {
            for (FeedDraw draw : draws.findExpiredUnflagged(oldest)) {
                draw.setRecoveryError(reason);
                flagged.accept("draw " + draw.getId() + " of account " + draw.getTenantId());
            }
            for (FeedReturn give : returns.findExpiredUnflagged(oldest)) {
                give.setRecoveryError(reason);
                flagged.accept("return " + give.getId() + " of feed issue " + give.getIssueId() + " of account "
                        + give.getTenantId());
            }
        });
    }
}
