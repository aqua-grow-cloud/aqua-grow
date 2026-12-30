package com.aquagrow.finance.dto;

import java.util.List;

/** One page of the list, newest first; {@code total} and {@code totals} cover every page. */
public record SalePage(List<SaleResponse> items, long total, int page, int size, SaleTotals totals) {
}
