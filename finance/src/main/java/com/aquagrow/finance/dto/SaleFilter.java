package com.aquagrow.finance.dto;

import com.aquagrow.finance.model.SaleStatus;

import java.time.LocalDate;

/**
 * What the list shows. An absent value does not restrict it. {@code buyer} is part of the name, in any case;
 * {@code open} keeps only what is unpaid or part-paid.
 */
public record SaleFilter(LocalDate from, LocalDate to, String batchId, String buyer, SaleStatus status, boolean open) {
}
