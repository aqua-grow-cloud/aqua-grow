package com.aquagrow.warehouse.security;

/**
 * Who is making the request.
 *
 * @param accountId   the company itself or one of its branches
 * @param companyId   the company that owns the caller's records
 * @param companyName the company's name, if stated
 * @param operator    holds {@code warehouse-admin} or {@code wh-operator}
 * @param system      the api's service account. It names the company in headers; with none named (its recovery
 *                    calls) the ids are null.
 */
public record Caller(String accountId, String companyId, String companyName, boolean operator, boolean system) {
}
