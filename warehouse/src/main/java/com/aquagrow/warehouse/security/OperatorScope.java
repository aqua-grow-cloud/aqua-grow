package com.aquagrow.warehouse.security;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Work that reads or writes across companies: inside {@link #call} the tenant filter is off and
 * {@link TenantGuard} permits any owner.
 *
 * Only operator controllers and the draw, return and system services use it. Who may reach those is decided by
 * {@code SecurityConfig}; this class checks no roles.
 */
public final class OperatorScope {

    private static final String FILTER = "tenantFilter";

    private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();

    private OperatorScope() {
    }

    static boolean isActive() {
        return ACTIVE.get() != null;
    }

    public static <T> T call(Supplier<T> work) {
        if (isActive()) {
            return work.get();
        }
        // Changes already pending were made under the caller's own rights, so they are checked under them
        flush();
        Session session = boundSession();
        boolean filtered = session != null && session.getEnabledFilter(FILTER) != null;
        if (filtered) {
            session.disableFilter(FILTER);
        }
        ACTIVE.set(true);
        try {
            T result = work.get();
            // Otherwise they would be written at commit, after the scope has ended, and refused
            flush();
            return result;
        } finally {
            ACTIVE.remove();
            if (filtered) {
                applyFilter(session);
            }
        }
    }

    /** Limits queries on this session to the caller's company. A caller without one sees nothing. */
    static void applyFilter(Session session) {
        Caller caller = CallerContext.get();
        if (caller != null && !isActive()) {
            session.enableFilter(FILTER).setParameter("tenantId", Objects.toString(caller.companyId(), ""));
        }
    }

    private static void flush() {
        Session session = boundSession();
        if (session != null && TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            session.flush();
        }
    }

    /** The session of the current request or transaction, if there is one. */
    private static Session boundSession() {
        for (Object resource : TransactionSynchronizationManager.getResourceMap().values()) {
            if (resource instanceof EntityManagerHolder holder) {
                return holder.getEntityManager().unwrap(Session.class);
            }
        }
        return null;
    }
}
