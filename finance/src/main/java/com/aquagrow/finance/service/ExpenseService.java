package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

/** Every write to the farm's expenses. */
@Service
@RequiredArgsConstructor
@Transactional
public class ExpenseService {

    private static final int MAX_TEXT = 255;

    private static final int MAX_DESCRIPTION = 2000;

    private final ExpenseRepository expenses;
    private final Clock clock;

    public record NewExpense(LocalDate date, ExpenseType type, String detail, BigDecimal amount, String description,
                             String payee, String batchId, String batchName) {
    }

    /** Records an expense a person typed in. */
    public Expense enter(NewExpense e) {
        Money.positive(e.amount());
        requireNotAfterToday(e.date());
        return expenses.save(build(e, ExpenseSource.ENTERED, null, Money.ZERO));
    }

    /**
     * Records an expense on behalf of another part of finance, such as a lease. It may be dated after today, and may
     * be negative.
     *
     * @param recovered the part already settled by keeping back an advance
     */
    public Expense post(NewExpense e, ExpenseSource source, String sourceId, BigDecimal recovered) {
        return expenses.save(build(e, source, sourceId, recovered));
    }

    private Expense build(NewExpense e, ExpenseSource source, String sourceId, BigDecimal recovered) {
        if (e.date() == null) {
            throw new BusinessException("A date is needed");
        }
        if (e.type() == null) {
            throw new BusinessException("A type is needed");
        }
        BigDecimal amount = Money.exact(e.amount());
        BigDecimal recoveredAmount = Money.exact(recovered);
        if (!Money.isPartOf(recoveredAmount, amount)) {
            throw new BusinessException("The recovered advance cannot be more than the amount");
        }
        String batchId = text(e.batchId(), MAX_TEXT, "batch");
        String batchName = text(e.batchName(), MAX_TEXT, "batch name");
        if (batchId != null && batchName == null) {
            throw new BusinessException("The batch's name is needed");
        }
        Caller caller = CallerContext.require();
        return Expense.builder()
                .tenantId(caller.tenantId())
                .date(e.date())
                .type(e.type())
                .detail(text(e.detail(), MAX_TEXT, "detail"))
                .amount(amount)
                .description(text(e.description(), MAX_DESCRIPTION, "description"))
                .payee(text(e.payee(), MAX_TEXT, "payee"))
                .batchId(batchId)
                .batchName(batchName)
                .source(source)
                .sourceId(sourceId)
                .recoveredAmount(recoveredAmount)
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build();
    }

    private void requireNotAfterToday(LocalDate date) {
        if (date != null && date.isAfter(LocalDate.now(clock))) {
            throw new BusinessException("The date cannot be after today");
        }
    }

    /** Trimmed, with nothing for a blank. */
    private static String text(String value, int max, String what) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new BusinessException("The " + what + " can have at most " + max + " characters");
        }
        return trimmed;
    }
}
