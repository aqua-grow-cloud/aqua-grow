package com.aquagrow.finance.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param open           how many sales are unpaid or part-paid
 * @param owed           what is still due for them
 * @param withoutHarvest standing payments whose harvest no longer exists
 */
public record SaleTodo(int open, BigDecimal owed, List<SalePaymentResponse> withoutHarvest) {
}
