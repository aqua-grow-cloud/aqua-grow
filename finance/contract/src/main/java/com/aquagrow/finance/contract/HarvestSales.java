package com.aquagrow.finance.contract;

import java.util.List;
import java.util.Optional;

/**
 * The farm's harvests, for finance. Call it before running a query of your own and never inside a transaction: it takes
 * a connection from the farm's pool.
 */
public interface HarvestSales {

    /** Every harvest of this company, in no particular order. */
    List<HarvestSale> of(String tenantId);

    /** This harvest, if it belongs to this company. */
    Optional<HarvestSale> find(String tenantId, String harvestId);
}
