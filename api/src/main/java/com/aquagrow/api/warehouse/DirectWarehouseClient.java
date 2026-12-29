package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.warehouse.contract.FeedWarehouse;
import com.aquagrow.warehouse.contract.FeedWarehouseRefusal;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.warehouse.contract.WarehouseCompany;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The {@link WarehouseClient} for a warehouse in the same process. A refusal keeps the status and message that the
 * warehouse's REST API answers, and a call that is safe to repeat is tried again after no usable answer.
 * <p>
 * Every call runs on a thread of this client, which has nothing of farm's: no transaction, session, tenant or user.
 * <p>
 * The read timeout counts from the moment the call is handed over. After it the outcome is unknown: a call
 * that has started finishes, and one still waiting for a thread never runs.
 */
public class DirectWarehouseClient implements WarehouseClient, AutoCloseable {

    // Named after the interface, so that log lines and logging settings stay as they were
    private static final Logger log = LoggerFactory.getLogger(WarehouseClient.class);

    private static final int THREADS = 5;

    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(THREADS, THREADS, 0, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), threads());
    private final FeedWarehouse warehouse;
    private final WarehouseProperties properties;
    private final Supplier<WarehouseCompany> company;

    /** @param company the company of the current call; throws if there is none */
    public DirectWarehouseClient(FeedWarehouse warehouse, WarehouseProperties properties,
                                 Supplier<WarehouseCompany> company) {
        this.warehouse = warehouse;
        this.properties = properties;
        this.company = company;
    }

    // ---- For the company of the current call ----

    @Override
    public String me() {
        return forCompany(true, named -> new WarehouseApi.Me(warehouse.me(named))).status();
    }

    @Override
    public String requestEnrolment(String name) {
        return forCompany(true, named -> new WarehouseApi.Me(warehouse.requestEnrolment(named, name))).status();
    }

    @Override
    public List<WarehouseApi.Availability> availability() {
        return forCompany(true, warehouse::availability);
    }

    @Override
    public WarehouseApi.Access requestAccess(String idempotencyKey, String jsonBody) {
        return forCompany(true, named -> warehouse.requestAccess(named, idempotencyKey, jsonBody));
    }

    @Override
    public WarehouseApi.AccessChange changeAccess(String idempotencyKey, String accessId,
                                                  WarehouseApi.AccessChangeRequest request) {
        return forCompany(true, named -> warehouse.changeAccess(named, idempotencyKey, accessId, request));
    }

    @Override
    public List<WarehouseApi.Access> myAccesses() {
        return forCompany(true, warehouse::myAccesses);
    }

    @Override
    public String collectToken(String accessId) {
        return forCompany(false, named -> new WarehouseApi.TokenResponse(warehouse.collectToken(named, accessId)))
                .token();
    }

    @Override
    public WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, String jsonBody) {
        return forCompany(true, named -> warehouse.draw(named, idempotencyKey, feedToken, jsonBody));
    }

    @Override
    public WarehouseApi.ReturnResult returnFeed(String idempotencyKey, String issueId, BigDecimal kg) {
        return forCompany(true, named -> warehouse.returnFeed(named, idempotencyKey, issueId, kg));
    }

    // ---- With no user: undoing, returning and closing, for the company named in the request ----

    @Override
    public WarehouseApi.DrawResult systemCancelDraw(String companyId, String idempotencyKey) {
        return send(true, () -> warehouse.systemCancelDraw(companyId, idempotencyKey));
    }

    @Override
    public WarehouseApi.ReturnResult systemReturn(String idempotencyKey, String companyId, String issueId,
                                                  BigDecimal kg) {
        return send(true, () -> warehouse.systemReturn(idempotencyKey, companyId, issueId, kg));
    }

    @Override
    public WarehouseApi.Access systemCloseAccess(String companyId, String accessId) {
        return send(true, () -> warehouse.systemCloseAccess(companyId, accessId));
    }

    // ---- Plumbing ----

    /** The company is read here, on the caller's thread, where the user is signed in. */
    private <T> T forCompany(boolean repeatable, Function<WarehouseCompany, T> request) {
        WarehouseCompany named = company.get();
        return send(repeatable, () -> request.apply(named));
    }

    /** Tries a repeatable request again after no usable answer, up to {@code warehouse.max-attempts}. */
    private <T> T send(boolean repeatable, Supplier<T> request) {
        int attempts = repeatable ? Math.max(1, properties.getMaxAttempts()) : 1;
        for (int attempt = 1; ; attempt++) {
            try {
                return call(request);
            } catch (WarehouseUnavailableException unavailable) {
                if (attempt >= attempts) {
                    throw unavailable;
                }
                log.info("Asking the feed warehouse again after no usable answer");
                pause();
            }
        }
    }

    private void pause() {
        try {
            Thread.sleep(properties.getRetryBackoff());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WarehouseUnavailableException(e);
        }
    }

    private <T> T call(Supplier<T> request) {
        Duration timeout = properties.getReadTimeout();
        Call<T> call = new Call<>(request);
        T answer;
        try {
            pool.execute(call);
            answer = call.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof FeedWarehouseRefusal refusal) {
                throw refused(refusal);
            }
            // Without its message, which may quote the request
            log.warn("The feed warehouse failed with {}", e.getCause().getClass().getName());
            throw new WarehouseUnavailableException(e.getCause());
        } catch (TimeoutException e) {
            giveUp(call);
            log.warn("The feed warehouse did not answer within {}", timeout);
            throw new WarehouseUnavailableException(e);
        } catch (InterruptedException e) {
            giveUp(call);
            Thread.currentThread().interrupt();
            throw new WarehouseUnavailableException(e);
        } catch (RejectedExecutionException | CancellationException e) {
            log.warn("The feed warehouse is not asked any more: the application is stopping");
            throw new WarehouseUnavailableException(e);
        }
        if (answer == null) {
            throw new WarehouseUnavailableException();
        }
        return answer;
    }

    /** Never interrupts a call that has started: it may be about to commit. */
    private void giveUp(Call<?> call) {
        call.cancel(false);
        pool.remove(call);
    }

    /** How many calls wait for a thread. For tests. */
    int waitingCalls() {
        return pool.getQueue().size();
    }

    /** Only a 4xx is a refusal. A 401 would be about the api itself, not about the request. */
    private static RuntimeException refused(FeedWarehouseRefusal refusal) {
        int status = refusal.getStatus();
        if (status < 400 || status > 499 || status == 401) {
            log.warn("The feed warehouse failed with {}", status);
            return new WarehouseUnavailableException(refusal);
        }
        return new WarehouseRefusalException(status, StringUtils.hasText(refusal.getMessage())
                ? refusal.getMessage() : "The feed warehouse refused the request (" + status + ")");
    }

    /**
     * Takes no new calls and waits up to the read timeout for the others. Farm closes before its modules, so the
     * warehouse still answers meanwhile.
     */
    @Override
    public void close() {
        pool.shutdown();
        boolean ended = false;
        try {
            ended = pool.awaitTermination(properties.getReadTimeout().toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!ended) {
            List<Runnable> waiting = new ArrayList<>();
            pool.getQueue().drainTo(waiting);
            waiting.forEach(call -> ((Call<?>) call).cancel(false));
            log.warn("Stopping before the feed warehouse has answered every call");
        }
    }

    private static ThreadFactory threads() {
        ThreadFactory factory = Thread.ofPlatform().name("warehouse-direct-", 1).daemon()
                // The first callers' threads create them
                .inheritInheritableThreadLocals(false)
                // Only a BrokenThread gets here
                .uncaughtExceptionHandler((thread, thrown) -> {
                })
                .factory();
        return task -> {
            Thread thread = factory.newThread(task);
            // Otherwise the system's class loader, which does not find the classes inside the application's jar
            thread.setContextClassLoader(DirectWarehouseClient.class.getClassLoader());
            return thread;
        };
    }

    /**
     * One try. If it fails with anything but a refusal, it ends its thread, and the pool starts a new one: whatever
     * the failure left bound to the thread would make the warehouse refuse every later call on it.
     */
    private static final class Call<T> extends FutureTask<T> {

        private boolean broken;

        Call(Supplier<T> request) {
            super(request::get);
        }

        @Override
        protected void setException(Throwable thrown) {
            broken = !(thrown instanceof FeedWarehouseRefusal);
            super.setException(thrown);
        }

        @Override
        public void run() {
            super.run();
            if (broken) {
                throw new BrokenThread();
            }
        }
    }

    private static final class BrokenThread extends RuntimeException {
    }
}
