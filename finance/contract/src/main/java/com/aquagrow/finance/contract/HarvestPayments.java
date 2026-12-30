package com.aquagrow.finance.contract;

/**
 * Finance's payments on harvests, for the farm. Call it before running a query of your own and never inside a
 * transaction: it takes a connection from finance's pool.
 */
public interface HarvestPayments {

    /** Whether any payment on this company's harvest stands: one that was not reversed. */
    boolean exist(String tenantId, String harvestId);
}
