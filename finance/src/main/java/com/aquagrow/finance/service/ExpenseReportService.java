package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseDetail;
import com.aquagrow.finance.dto.ExpenseFilter;
import com.aquagrow.finance.dto.ExpensePage;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.ExpenseSummary;
import com.aquagrow.finance.dto.Totals;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.repository.ExpenseRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** What the farm has spent. An expense dated after today is upcoming, and joins the totals on its day. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ExpenseReportService {

    private static final LocalDate EARLIEST = LocalDate.of(1, 1, 1);

    private static final LocalDate LATEST = LocalDate.of(9999, 12, 31);

    private static final int MAX_PAGE_SIZE = 200;

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("date"), Sort.Order.desc("createdAt"),
            Sort.Order.desc("id"));

    private final ExpenseRepository expenses;
    private final Clock clock;

    public ExpenseSummary summary(LocalDate from, LocalDate to, String batchId) {
        LocalDate today = LocalDate.now(clock);
        Totals period = expenses.totals(start(from), end(to, today), batchId);
        Totals upcoming = expenses.totals(today.plusDays(1), LATEST, batchId);
        return new ExpenseSummary(period.amount(), period.recovered(),
                period.amount().subtract(period.recovered()), upcoming.amount());
    }

    /** Every expense of the period up to today; their amounts add up to the summary's. */
    public List<ExpenseResponse> entries(LocalDate from, LocalDate to, String batchId) {
        return expenses.entries(start(from), end(to, LocalDate.now(clock)), batchId).stream()
                .map(ExpenseResponse::of)
                .toList();
    }

    public ExpensePage list(ExpenseFilter filter, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException("A page has 1 to " + MAX_PAGE_SIZE + " expenses");
        }
        Page<Expense> found = expenses.findAll(matching(filter), PageRequest.of(page, size, NEWEST_FIRST));
        return new ExpensePage(found.map(ExpenseResponse::of).getContent(), found.getTotalElements(), page, size);
    }

    public ExpenseDetail detail(String id) {
        return new ExpenseDetail(ExpenseResponse.of(expenses.findById(id).orElseThrow(NotFoundException::new)));
    }

    private static LocalDate start(LocalDate from) {
        return from == null ? EARLIEST : from;
    }

    private static LocalDate end(LocalDate to, LocalDate today) {
        return to == null || to.isAfter(today) ? today : to;
    }

    private static Specification<Expense> matching(ExpenseFilter filter) {
        return (expense, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (filter.from() != null) {
                all.add(cb.greaterThanOrEqualTo(expense.get("date"), filter.from()));
            }
            if (filter.to() != null) {
                all.add(cb.lessThanOrEqualTo(expense.get("date"), filter.to()));
            }
            if (filter.batchId() != null) {
                all.add(cb.equal(expense.get("batchId"), filter.batchId()));
            }
            if (filter.type() != null) {
                all.add(cb.equal(expense.get("type"), filter.type()));
            }
            if (filter.needsReview() != null) {
                all.add(cb.equal(expense.get("needsReview"), filter.needsReview()));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
    }
}
