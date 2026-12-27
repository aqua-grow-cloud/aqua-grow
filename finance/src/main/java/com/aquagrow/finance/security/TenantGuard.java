package com.aquagrow.finance.security;

import lombok.extern.slf4j.Slf4j;

/**
 * Enforces ownership on every record, whichever way it reaches the database.
 *
 * Hibernate's tenant filter only applies to queries. A lookup by primary key (findById), the load that precedes an
 * update or delete, and a "save" of an object that carries an existing id all bypass it. The guard runs from
 * {@link TenantGuardListener} on every load, insert, update and delete, so a new endpoint cannot forget it.
 *
 * Rules, with the caller's tenant taken from {@link CallerContext}:
 * <ul>
 *   <li>loading a record of another tenant is refused as "not found";</li>
 *   <li>creating, changing or deleting a record of another tenant is refused;</li>
 *   <li>a new record without an owner is given the caller's tenant;</li>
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
        Caller caller = CallerContext.get();
        if (caller != null && entity instanceof TenantOwned owned && owned.getTenantId() == null) {
            owned.setTenantId(caller.tenantId());
        }
        check(entity, "create", TenantIsolationException.Kind.FORBIDDEN);
    }

    public static void checkWrite(Object entity, String operation) {
        check(entity, operation, TenantIsolationException.Kind.FORBIDDEN);
    }

    private static void check(Object entity, String operation, TenantIsolationException.Kind kind) {
        Caller caller = CallerContext.get();
        if (!(entity instanceof TenantOwned owned) || caller == null) {
            return;
        }
        String owner = owned.getTenantId();
        if (owner != null && owner.equals(caller.tenantId())) {
            return;
        }
        log.warn("AUDIT cross-tenant access blocked: {} of {} (owned by tenant {}) by a user of tenant {}",
                operation, entity.getClass().getSimpleName(), owner, caller.tenantId());
        throw new TenantIsolationException(kind);
    }
}
