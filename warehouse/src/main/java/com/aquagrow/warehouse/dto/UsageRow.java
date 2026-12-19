package com.aquagrow.warehouse.dto;

import java.math.BigDecimal;
import java.time.YearMonth;

/**
 * The feed of one type that a company's batch was fed in one month, by feeding date, net of returns.
 *
 * @param batchName the batch's name as its draws state it
 */
public record UsageRow(String companyId, String companyName, String batchId, String batchName, YearMonth month,
                       String feedType, BigDecimal netKg) {

    /** As the usage query selects it. */
    public UsageRow(String companyId, String companyName, String batchId, String batchName, Integer year,
                    Integer month, String feedType, BigDecimal netKg) {
        this(companyId, companyName, batchId, batchName, YearMonth.of(year, month), feedType, netKg);
    }
}
