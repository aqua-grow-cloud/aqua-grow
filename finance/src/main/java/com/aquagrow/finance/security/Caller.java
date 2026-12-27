package com.aquagrow.finance.security;

/**
 * Who is making the request.
 *
 * @param tenantId       the farm whose records the caller works with. A branch keeps its own.
 * @param parentTenantId the main account, when the caller belongs to a branch
 * @param userName       the login name, kept with everything the caller records
 */
public record Caller(String tenantId, String parentTenantId, String userName) {

    public boolean isBranch() {
        return parentTenantId != null && !parentTenantId.equals(tenantId);
    }
}
