package com.aquagrow.warehouse.contract;

/**
 * The company a warehouse call is made for. The application decides this from the signed-in user; the warehouse takes
 * it on trust from the service account.
 *
 * @param companyId   the company that owns the records
 * @param accountId   the company itself or one of its branches
 * @param companyName may be null
 * @param userId      who asked, for the warehouse's log; may be null
 */
public record WarehouseCompany(String companyId, String accountId, String companyName, String userId) {
}
