package com.aquagrow.finance.dto;

import java.util.List;

/** One page of the list, newest first; {@code total} counts every page. */
public record ExpensePage(List<ExpenseResponse> items, long total, int page, int size) {
}
