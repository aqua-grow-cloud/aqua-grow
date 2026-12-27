package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Dates and months as the pages write them. */
final class Dates {

    /** The first month that can be paid, and the start of what was always so. */
    static final YearMonth FIRST_MONTH = YearMonth.of(2000, 1);

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ENGLISH);

    private Dates() {
    }

    /** 1 Jul 2027 */
    static String text(LocalDate date) {
        return DAY.format(date);
    }

    /** July 2027 */
    static String text(YearMonth month) {
        return MONTH.format(month);
    }

    /** Refuses a missing month and one that must be a typing mistake. */
    static void requireMonth(YearMonth month, YearMonth last) {
        if (month == null) {
            throw new BusinessException("A month is needed");
        }
        if (month.isBefore(FIRST_MONTH) || month.isAfter(last.plusYears(5))) {
            throw new BusinessException("The year " + month.getYear() + " cannot be right");
        }
    }

    /** Refuses a month that has not begun: nobody has worked in it. */
    static void requireBegun(YearMonth month, YearMonth now) {
        requireMonth(month, now);
        if (month.isAfter(now)) {
            throw new BusinessException(text(month) + " has not begun yet");
        }
    }

    /** What a month's work costs belongs to its last day, or to today while the month still runs. */
    static LocalDate costDate(YearMonth month, LocalDate today) {
        return month.atEndOfMonth().isBefore(today) ? month.atEndOfMonth() : today;
    }
}
