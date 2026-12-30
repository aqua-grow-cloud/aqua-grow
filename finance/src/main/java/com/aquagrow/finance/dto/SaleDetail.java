package com.aquagrow.finance.dto;

import java.util.List;

/** @param payments every payment and reversal, oldest first */
public record SaleDetail(SaleResponse sale, List<SalePaymentResponse> payments) {
}
