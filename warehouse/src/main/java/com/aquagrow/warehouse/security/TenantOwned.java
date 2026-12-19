package com.aquagrow.warehouse.security;

/** An entity that belongs to one tenant: a company, or the warehouse operator. Every entity stored in the database implements this. */
public interface TenantOwned {

    String getTenantId();

    void setTenantId(String tenantId);
}
