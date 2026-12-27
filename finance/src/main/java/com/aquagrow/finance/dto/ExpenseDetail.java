package com.aquagrow.finance.dto;

import java.util.List;

/**
 * @param payments every payment and reversal, oldest first
 * @param history  the original, and each reversal and replacement since, in order
 */
public record ExpenseDetail(ExpenseResponse expense, List<PaymentResponse> payments, List<HistoryEntry> history) {
}
