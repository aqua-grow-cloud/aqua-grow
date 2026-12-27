package com.aquagrow.finance.security;

/** An entity that belongs to one tenant: a farm, or one of its branches. Every entity stored in the database implements this. */
public interface TenantOwned {

    String getTenantId();

    void setTenantId(String tenantId);
}
