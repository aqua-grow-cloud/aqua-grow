package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.Payment;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.PaymentRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

/**
 * Every write to the farm's expenses and their payments. A change to an existing expense holds its row, so what is due
 * cannot be paid twice. Nothing is deleted: a mistake is reversed, and stays in the history.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ExpenseService {

    static final int MAX_TEXT = 255;

    private static final int MAX_DESCRIPTION = 2000;

    static final int MAX_REASON = 500;

    /** Anything earlier is a year still being typed, such as 0026. */
    private static final LocalDate EARLIEST = LocalDate.of(2000, 1, 1);

    private final ExpenseRepository expenses;
    private final PaymentRepository payments;
    private final EntityManager entityManager;
    private final Clock clock;

    public record NewExpense(LocalDate date, ExpenseType type, String detail, BigDecimal amount, String description,
                             String payee, String batchId, String batchName) {
    }

    public record NewPayment(LocalDate date, PaymentMethod method, BigDecimal amount) {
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

    /**
     * Records an expense from a file, with what was paid for it on the same date. It may be negative, as a farm's
     * old records can be.
     *
     * @param fileId tells the expenses of one file apart from another's
     */
    public Expense enterImported(NewExpense e, BigDecimal paid, PaymentMethod method, String fileId) {
        requireNotAfterToday(e.date());
        Expense expense = expenses.save(build(e, ExpenseSource.IMPORT, fileId, Money.ZERO));
        BigDecimal amount = Money.exact(paid);
        if (!Money.isPartOf(amount, expense.getAmount())) {
            throw new BusinessException("What is paid cannot be more than the amount");
        }
        if (amount.signum() != 0) {
            savePayment(expense, new NewPayment(e.date(), method, amount));
        }
        return expense;
    }

    /** Records money handed over, or for a negative expense money that came back. It cannot be more than is due. */
    public Payment pay(String expenseId, NewPayment p) {
        BigDecimal amount = Money.exact(p.amount());
        requirePayable(p.date(), p.method());
        Expense expense = lockLive(expenseId);
        BigDecimal due = expense.getAmount().subtract(settled(expense));
        if (due.signum() == 0) {
            throw new BusinessException("Nothing is due for this expense");
        }
        if (amount.signum() != due.signum()) {
            throw new BusinessException(due.signum() > 0 ? "The amount must be more than zero"
                    : "This expense is negative, so its payment must be negative too");
        }
        if (!Money.isPartOf(amount, due)) {
            throw new BusinessException("Only ₹" + due.toPlainString() + " is due");
        }
        return savePayment(expense, new NewPayment(p.date(), p.method(), amount));
    }

    /** A payment has a date that has come, and a method. */
    void requirePayable(LocalDate date, PaymentMethod method) {
        requireDate(date);
        requireNotAfterToday(date);
        if (method == null) {
            throw new BusinessException("A payment method is needed");
        }
    }

    private Payment savePayment(Expense expense, NewPayment p) {
        Caller caller = CallerContext.require();
        return payments.save(Payment.builder()
                .tenantId(caller.tenantId())
                .expenseId(expense.getId())
                .date(p.date())
                .method(p.method())
                .amount(p.amount())
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
    }

    /** Takes a payment back, on its original date. */
    public Payment reversePayment(String paymentId, String reason) {
        String why = requireReason(reason);
        Payment payment = payments.findById(paymentId).orElseThrow(NotFoundException::new);
        String expenseId = payment.getExpenseId();
        lock(expenseId);
        // A payment made earlier in this transaction may not be in the database yet
        entityManager.flush();
        entityManager.refresh(payment);
        if (!payment.getExpenseId().equals(expenseId)) {
            throw new BusinessException("This expense was just corrected. Refresh and try again.");
        }
        if (payment.getReversalOf() != null || payment.getReversedById() != null) {
            throw new BusinessException("This payment was already reversed");
        }
        Caller caller = CallerContext.require();
        Payment reversal = payments.save(Payment.builder()
                .tenantId(caller.tenantId())
                .expenseId(expenseId)
                .date(payment.getDate())
                .method(payment.getMethod())
                .amount(payment.getAmount().negate())
                .reversalOf(payment.getId())
                .reason(why)
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
        payment.setReversedById(reversal.getId());
        return reversal;
    }

    /** Reverses an expense a person entered or imported, and records what it should have been. */
    public Expense correct(String expenseId, NewExpense replacement, String reason) {
        ExpenseSource source = requireMadeByHand(expenseId);
        // Copied and imported expenses may be negative
        if (source == ExpenseSource.ENTERED) {
            Money.positive(replacement.amount());
        }
        requireNotAfterToday(replacement.date());
        return replace(expenseId, replacement, reason);
    }

    /** Reverses an expense a person entered or imported. Its payments must be reversed first. */
    public void cancel(String expenseId, String reason) {
        requireMadeByHand(expenseId);
        withdraw(expenseId, reason);
    }

    /**
     * Corrects an expense of any source, for the lease, pay and bill services. Its payments and recovered advance
     * move to the replacement.
     */
    public Expense replace(String expenseId, NewExpense replacement, String reason) {
        String why = requireReason(reason);
        Expense original = lockLive(expenseId);
        Expense corrected = build(replacement, original.getSource(), original.getSourceId(),
                original.getRecoveredAmount());
        BigDecimal settled = settled(original);
        if (!Money.isPartOf(settled, corrected.getAmount())) {
            throw new BusinessException("₹" + settled.toPlainString()
                    + " is already settled. Reverse a payment before correcting the amount below that.");
        }
        corrected.setReplacesId(original.getId());
        corrected.setReason(why);
        corrected.setLegacyMacro(original.getLegacyMacro());
        corrected.setLegacyCategory(original.getLegacyCategory());
        corrected.setLegacySubType(original.getLegacySubType());
        reverse(original, why);
        expenses.save(corrected);
        payments.historyFor(original.getId())
                .forEach(payment -> payment.setExpenseId(corrected.getId()));
        return corrected;
    }

    /** Cancels an expense of any source, for the lease, pay and bill services. */
    public void withdraw(String expenseId, String reason) {
        String why = requireReason(reason);
        Expense original = lockLive(expenseId);
        if (payments.paidFor(original.getId()).signum() != 0) {
            throw new BusinessException("Reverse the payments of this expense before cancelling it");
        }
        reverse(original, why);
    }

    /** Cancels an expense of any source together with its payments, for a pay slip. */
    public void withdrawWithPayments(String expenseId, String reason) {
        String why = requireReason(reason);
        Expense original = lockLive(expenseId);
        payments.historyFor(expenseId).stream()
                .filter(payment -> payment.getReversalOf() == null && payment.getReversedById() == null)
                .forEach(payment -> reversePayment(payment.getId(), why));
        reverse(original, why);
    }

    /** Settles the type of a copied expense. It was never right or wrong, so nothing is reversed. */
    public Expense review(String expenseId, ExpenseType type, String detail) {
        Expense expense = lockLive(expenseId);
        if (!expense.isNeedsReview()) {
            throw new BusinessException("This expense is not waiting for review");
        }
        if (type == null) {
            throw new BusinessException("A type is needed");
        }
        expense.setType(type);
        expense.setDetail(text(detail, MAX_TEXT, "detail"));
        expense.setNeedsReview(false);
        return expense;
    }

    /** Adds the expense again with its amounts negated, on its own date. */
    private void reverse(Expense original, String reason) {
        Caller caller = CallerContext.require();
        Expense reversal = expenses.save(Expense.builder()
                .tenantId(caller.tenantId())
                .date(original.getDate())
                .type(original.getType())
                .detail(original.getDetail())
                .amount(original.getAmount().negate())
                .description(original.getDescription())
                .payee(original.getPayee())
                .batchId(original.getBatchId())
                .batchName(original.getBatchName())
                .source(original.getSource())
                .sourceId(original.getSourceId())
                .recoveredAmount(original.getRecoveredAmount().negate())
                .reversalOf(original.getId())
                .reason(reason)
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
        original.setReversedById(reversal.getId());
    }

    /** The expense as it is now, held until the transaction ends. */
    private Expense lock(String expenseId) {
        Expense expense = expenses.lock(expenseId).orElseThrow(NotFoundException::new);
        // If it was already loaded in this transaction, the query returned it as it was then
        entityManager.refresh(expense);
        return expense;
    }

    private Expense lockLive(String expenseId) {
        Expense expense = lock(expenseId);
        if (!expense.isLive()) {
            throw new BusinessException("This expense was already corrected or cancelled");
        }
        return expense;
    }

    private BigDecimal settled(Expense expense) {
        return expense.getRecoveredAmount().add(payments.paidFor(expense.getId()));
    }

    private ExpenseSource requireMadeByHand(String expenseId) {
        ExpenseSource source = expenses.findById(expenseId).orElseThrow(NotFoundException::new).getSource();
        if (source != ExpenseSource.ENTERED && source != ExpenseSource.IMPORT) {
            throw new BusinessException("This expense was made by a lease, a pay run or a bill. Correct it there.");
        }
        return source;
    }

    static String requireReason(String reason) {
        String text = text(reason, MAX_REASON, "reason");
        if (text == null) {
            throw new BusinessException("A reason is needed");
        }
        return text;
    }

    private Expense build(NewExpense e, ExpenseSource source, String sourceId, BigDecimal recovered) {
        requireDate(e.date());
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

    static void requireDate(LocalDate date) {
        if (date == null) {
            throw new BusinessException("A date is needed");
        }
        if (date.isBefore(EARLIEST)) {
            throw new BusinessException("The year " + date.getYear() + " cannot be right");
        }
    }

    void requireNotAfterToday(LocalDate date) {
        if (date != null && date.isAfter(LocalDate.now(clock))) {
            throw new BusinessException("The date cannot be after today");
        }
    }

    static String required(String value, String what) {
        String text = text(value, MAX_TEXT, what);
        if (text == null) {
            throw new BusinessException("The " + what + " is needed");
        }
        return text;
    }

    /** Trimmed, with nothing for a blank. */
    static String text(String value, int max, String what) {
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
