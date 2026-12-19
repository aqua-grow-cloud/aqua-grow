package com.aquagrow.warehouse.security;

import lombok.extern.slf4j.Slf4j;

/**
 * Enforces company ownership on every record, whichever way it reaches the database.
 *
 * Hibernate's tenant filter only applies to queries. A lookup by primary key (findById), the load that precedes an
 * update or delete, and a "save" of an object that carries an existing id all bypass it. The guard runs from
 * {@link TenantGuardListener} on every load, insert, update and delete, so a new endpoint cannot forget it.
 *
 * Rules, with the caller's company taken from {@link CallerContext}:
 * <ul>
 *   <li>loading a record of another company is refused as "not found";</li>
 *   <li>creating, changing or deleting a record of another company is refused;</li>
 *   <li>a new record without an owner is given the caller's company;</li>
 *   <li>the system login has no company, so it reaches nothing outside {@link OperatorScope};</li>
 *   <li>inside {@link OperatorScope} any owner is permitted, and a new record must name its owner;</li>
 *   <li>when no caller is bound (startup, tests, background work) nothing is checked.</li>
 * </ul>
 */
@Slf4j
public final class TenantGuard {

    private TenantGuard() {
    }

    public static void checkLoad(Object entity) {
        check(entity, "load", TenantIsolationException.Kind.NOT_FOUND);
    }

    public static void checkPersist(Object entity) {
        if (!(entity instanceof TenantOwned owned)) {
            return;
        }
        if (owned.getTenantId() == null) {
            if (OperatorScope.isActive()) {
                // Defaulting to the caller's company would hand an operator's or a client's record to the wrong owner
                throw new IllegalStateException(
                        "A record saved in operator scope must name its owner: " + entity.getClass().getSimpleName());
            }
            Caller caller = CallerContext.get();
            if (caller != null) {
                owned.setTenantId(caller.companyId());
            }
        }
        check(entity, "create", TenantIsolationException.Kind.FORBIDDEN);
    }

    public static void checkWrite(Object entity, String operation) {
        check(entity, operation, TenantIsolationException.Kind.FORBIDDEN);
    }

    private static void check(Object entity, String operation, TenantIsolationException.Kind kind) {
        Caller caller = CallerContext.get();
        if (!(entity instanceof TenantOwned owned) || caller == null || OperatorScope.isActive()) {
            return;
        }
        String owner = owned.getTenantId();
        if (owner != null && owner.equals(caller.companyId())) {
            return;
        }
        log.warn("AUDIT cross-company access blocked: {} of {} (owned by tenant {}) by a user of tenant {}",
                operation, entity.getClass().getSimpleName(), owner, caller.companyId());
        throw new TenantIsolationException(kind);
    }
}
