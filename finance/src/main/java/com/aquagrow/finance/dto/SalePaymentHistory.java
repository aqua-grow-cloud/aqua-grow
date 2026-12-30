package com.aquagrow.finance.dto;

import java.util.List;

/**
 * One harvest's payments, without the harvest, which the farm may no longer have.
 *
 * @param payments every payment and reversal, in the order recorded
 */
public record SalePaymentHistory(List<SalePaymentResponse> payments) {
}
