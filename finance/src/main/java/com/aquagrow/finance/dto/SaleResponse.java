package com.aquagrow.finance.dto;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.model.SaleStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One harvest as a sale. Everything from the date to the weight may be null.
 *
 * @param due what it is worth less what is paid, negative if overpaid
 */
public record SaleResponse(String id, LocalDate date, String buyer, String batchId, String pondId, Double weightKg,
                           BigDecimal amount, BigDecimal paid, BigDecimal due, SaleStatus status) {

    public static SaleResponse of(HarvestSale sale, BigDecimal paid) {
        return new SaleResponse(sale.id(), sale.date(), sale.buyer(), sale.batchId(), sale.pondId(), sale.weightKg(),
                sale.amount(), paid, sale.amount().subtract(paid), SaleStatus.of(sale.amount(), paid));
    }
}
