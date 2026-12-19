package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.UsageRow;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.repository.FeedIssueRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * Monthly feed usage, over the months {@code from} to {@code to}, both included. Without {@code to} it ends this
 * month in {@code warehouse.time-zone}; without {@code from} it covers the twelve months up to {@code to}.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UsageService {

    private static final int DEFAULT_MONTHS = 12;

    private static final int MAX_MONTHS = 36;

    private final FeedIssueRepository issues;

    private final Clock clock;

    /** Every company's usage, for the operator, who calls it inside {@code OperatorScope}. */
    public List<UsageRow> forAllCompanies(YearMonth from, YearMonth to, String feedType) {
        Caller caller = CallerContext.get();
        if (caller == null || !caller.operator()) {
            throw new AccessDeniedException("Only the warehouse operator may do this");
        }
        return usage(null, from, to, feedType);
    }

    /** The usage of the caller's company, over all its accounts, whatever its enrolment says now. */
    public List<UsageRow> forMyCompany(YearMonth from, YearMonth to, String feedType) {
        Caller caller = CallerContext.get();
        if (caller == null || caller.companyId() == null) {
            // No company must not read as every company
            return List.of();
        }
        return usage(caller.companyId(), from, to, feedType);
    }

    private List<UsageRow> usage(String companyId, YearMonth from, YearMonth to, String feedType) {
        requireFourDigitYear(from);
        requireFourDigitYear(to);
        YearMonth last = to != null ? to : YearMonth.now(clock);
        YearMonth first = from != null ? from : last.minusMonths(DEFAULT_MONTHS - 1);
        if (first.isAfter(last)) {
            throw new BusinessException("The first month, " + first + ", is after the last, " + last);
        }
        if (ChronoUnit.MONTHS.between(first, last) >= MAX_MONTHS) {
            throw new BusinessException("At most " + MAX_MONTHS + " months can be reported at once");
        }
        String feedKey = feedType == null || feedType.isBlank() ? null : feedType.trim().toLowerCase(Locale.ROOT);
        return issues.monthlyUsage(companyId, first.atDay(1), last.atEndOfMonth(), feedKey);
    }

    private static void requireFourDigitYear(YearMonth month) {
        if (month != null && (month.getYear() < 1000 || month.getYear() > 9999)) {
            throw new BusinessException("The year of a month needs four digits");
        }
    }
}
