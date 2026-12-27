package com.aquagrow.finance.dto;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/**
 * @param fee     what the bill costs beyond its workers
 * @param expense what it costs in all and what is paid; cancelled with the bill
 */
public record ServiceBillResponse(String id, String companyId, String companyName, YearMonth month,
                                  List<BillLineResponse> lines, BigDecimal fee, ExpenseResponse expense) {
}
