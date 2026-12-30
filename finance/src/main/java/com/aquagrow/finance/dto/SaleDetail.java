package com.aquagrow.finance.dto;

import java.util.List;

/** @param payments every payment and reversal, in the order recorded */
public record SaleDetail(SaleResponse sale, List<SalePaymentResponse> payments) {
}
