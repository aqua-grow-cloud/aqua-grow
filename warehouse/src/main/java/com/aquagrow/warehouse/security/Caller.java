package com.aquagrow.warehouse.security;

/**
 * Who is making the request.
 *
 * @param accountId   the {@code tenant_id} of the login: the company itself or one of its branches
 * @param companyId   the company that owns the caller's records: {@code parent_tenant_id}, or {@code tenant_id}
 *                    when there is no parent
 * @param companyName the company's name as the login states it, if it does
 * @param operator    holds {@code warehouse-admin}
 * @param system      holds {@code warehouse-system}, the api's own service login, which has no tenant
 */
public record Caller(String accountId, String companyId, String companyName, boolean operator, boolean system) {
}
