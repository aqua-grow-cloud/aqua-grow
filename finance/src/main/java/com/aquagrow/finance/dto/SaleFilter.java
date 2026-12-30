package com.aquagrow.finance.dto;

import java.time.LocalDate;

/** What the list shows. An absent value does not restrict it. {@code buyer} is part of the name, in any case. */
public record SaleFilter(LocalDate from, LocalDate to, String batchId, String buyer) {
}
