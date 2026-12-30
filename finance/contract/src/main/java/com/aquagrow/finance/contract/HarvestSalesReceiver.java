package com.aquagrow.finance.contract;

/** Finance's side: takes the farm's harvests once the farm has started. */
public interface HarvestSalesReceiver {

    void connect(HarvestSales sales);
}
