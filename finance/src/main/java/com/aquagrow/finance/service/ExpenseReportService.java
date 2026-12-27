package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseDetail;
import com.aquagrow.finance.dto.ExpenseFilter;
import com.aquagrow.finance.dto.ExpensePage;
import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.ExpenseSummary;
import com.aquagrow.finance.dto.HistoryEntry;
import com.aquagrow.finance.dto.PaidExpense;
import com.aquagrow.finance.dto.PaymentResponse;
import com.aquagrow.finance.dto.Totals;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.Payment;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.PaymentRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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
    private final PaymentRepository payments;
    private final Clock clock;

    public ExpenseSummary summary(LocalDate from, LocalDate to, String batchId) {
        LocalDate today = LocalDate.now(clock);
        Totals period = expenses.totals(start(from), end(to, today), batchId);
        BigDecimal settled = period.recovered().add(payments.paidForPeriod(start(from), end(to, today), batchId));
        Totals upcoming = expenses.totals(today.plusDays(1), LATEST, batchId);
        return new ExpenseSummary(period.amount(), settled,
                period.amount().subtract(settled), upcoming.amount());
    }

    /** Every expense of the period up to today; their amounts add up to the summary's. */
    public List<ExpenseResponse> entries(LocalDate from, LocalDate to, String batchId) {
        LocalDate today = LocalDate.now(clock);
        return expenses.entries(start(from), end(to, today), batchId).stream()
                .map(e -> ExpenseResponse.of(e.expense(), e.paid(), today))
                .toList();
    }

    public ExpensePage list(ExpenseFilter filter, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException("A page has 1 to " + MAX_PAGE_SIZE + " expenses");
        }
        LocalDate today = LocalDate.now(clock);
        Page<Expense> found = expenses.findAll(matching(filter, today), PageRequest.of(page, size, NEWEST_FIRST));
        Map<String, BigDecimal> paid = expenses.withPaid(found.map(Expense::getId).getContent()).stream()
                .collect(Collectors.toMap(e -> e.expense().getId(), PaidExpense::paid));
        return new ExpensePage(found.map(e -> ExpenseResponse.of(e, paid.get(e.getId()), today)).getContent(),
                found.getTotalElements(), page, size);
    }

    public ExpenseDetail detail(String id) {
        Expense expense = expenses.findById(id).orElseThrow(NotFoundException::new);
        return new ExpenseDetail(ExpenseResponse.of(expense, payments.paidFor(id), LocalDate.now(clock)),
                payments.historyFor(id).stream().map(PaymentResponse::of).toList(),
                history(expense));
    }

    /** From the first version to the latest, whichever of them was asked for. */
    private List<HistoryEntry> history(Expense any) {
        Expense first = any.getReversalOf() == null ? any
                : expenses.findById(any.getReversalOf()).orElseThrow(NotFoundException::new);
        while (first.getReplacesId() != null) {
            first = expenses.findById(first.getReplacesId()).orElseThrow(NotFoundException::new);
        }
        List<HistoryEntry> steps = new ArrayList<>();
        for (Expense e = first; e != null; e = expenses.findByReplacesId(e.getId()).orElse(null)) {
            steps.add(HistoryEntry.of(e));
            if (e.getReversedById() != null) {
                steps.add(HistoryEntry.of(expenses.findById(e.getReversedById()).orElseThrow(NotFoundException::new)));
            }
        }
        return steps;
    }

    private static LocalDate start(LocalDate from) {
        return from == null ? EARLIEST : from;
    }

    private static LocalDate end(LocalDate to, LocalDate today) {
        return to == null || to.isAfter(today) ? today : to;
    }

    private static Specification<Expense> matching(ExpenseFilter filter, LocalDate today) {
        return (expense, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            all.add(cb.isNull(expense.get("reversalOf")));
            all.add(filter.status() == ExpenseStatus.CANCELLED ? cb.isNotNull(expense.get("reversedById"))
                    : cb.isNull(expense.get("reversedById")));
            if (filter.status() != null && filter.status() != ExpenseStatus.CANCELLED) {
                all.add(hasStatus(filter.status(), today, expense, query, cb));
            }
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
            if (filter.source() != null) {
                all.add(cb.equal(expense.get("source"), filter.source()));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
    }

    /** {@link ExpenseStatus#of} for a live expense, in SQL. */
    private static Predicate hasStatus(ExpenseStatus status, LocalDate today, Root<Expense> expense,
                                       CriteriaQuery<?> query, CriteriaBuilder cb) {
        Subquery<BigDecimal> paid = query.subquery(BigDecimal.class);
        Root<Payment> payment = paid.from(Payment.class);
        paid.select(cb.sum(payment.<BigDecimal>get("amount")))
                .where(cb.equal(payment.get("expenseId"), expense.get("id")));
        Expression<BigDecimal> settled = cb.sum(expense.<BigDecimal>get("recoveredAmount"),
                cb.coalesce(paid, BigDecimal.ZERO));
        if (status == ExpenseStatus.PAID) {
            return cb.equal(settled, expense.get("amount"));
        }
        Predicate open = cb.notEqual(settled, expense.get("amount"));
        if (status == ExpenseStatus.UPCOMING) {
            return cb.and(open, cb.greaterThan(expense.<LocalDate>get("date"), today));
        }
        return cb.and(open, cb.lessThanOrEqualTo(expense.<LocalDate>get("date"), today),
                status == ExpenseStatus.UNPAID ? cb.equal(settled, BigDecimal.ZERO)
                        : cb.notEqual(settled, BigDecimal.ZERO));
    }
}
