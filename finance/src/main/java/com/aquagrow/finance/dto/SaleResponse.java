package com.aquagrow.finance.dto;

import com.aquagrow.finance.contract.HarvestSale;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One harvest as a sale. Everything but the id and amount may be null. */
public record SaleResponse(String id, LocalDate date, String buyer, String batchId, String pondId, Double weightKg,
                           BigDecimal amount) {

    public static SaleResponse of(HarvestSale sale) {
        return new SaleResponse(sale.id(), sale.date(), sale.buyer(), sale.batchId(), sale.pondId(), sale.weightKg(),
                sale.amount());
    }
}
