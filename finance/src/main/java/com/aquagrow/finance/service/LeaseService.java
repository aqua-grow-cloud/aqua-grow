package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.PaidExpense;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseType;
import com.aquagrow.finance.model.Lease;
import com.aquagrow.finance.model.LeaseInstalment;
import com.aquagrow.finance.model.LeasePond;
import com.aquagrow.finance.model.Payment;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.LeaseInstalmentRepository;
import com.aquagrow.finance.repository.LeasePondRepository;
import com.aquagrow.finance.repository.LeaseRepository;
import com.aquagrow.finance.repository.PaymentRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewExpense;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every write to the farm's leases. Each instalment makes an expense on its due date, and is paid as one. A change to
 * an existing lease holds its row.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class LeaseService {

    /** Longer is a year typed wrong, such as 20271. */
    private static final int MAX_YEARS = 100;

    private static final int MAX_PONDS = 200;

    private static final int MAX_INSTALMENTS = 200;

    private static final BigDecimal MAX_ACRES = new BigDecimal("1000000");

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);

    private final LeaseRepository leases;
    private final LeasePondRepository leasePonds;
    private final LeaseInstalmentRepository leaseInstalments;
    private final ExpenseRepository expenses;
    private final PaymentRepository payments;
    private final ExpenseService expenseService;
    private final Clock clock;

    /** A pond of the farm app. */
    public record PondRef(String id, String name) {
    }

    public record NewInstalment(LocalDate dueDate, BigDecimal amount, String batchId, String batchName) {
    }

    /** @param replacesExpenseId a copied lease expense whose place this lease takes, or none */
    public record NewLease(String owner, List<PondRef> ponds, BigDecimal acres, BigDecimal ratePerAcre,
                           BigDecimal total, LocalDate start, LocalDate end, List<NewInstalment> instalments,
                           String replacesExpenseId) {
    }

    /** @param warnings what looks wrong but may be right, so that it was recorded all the same */
    public record LeaseResult(Lease lease, List<String> warnings) {
    }

    /**
     * Records a lease and an unpaid expense for each instalment. A copied expense that it replaces is cancelled in the
     * same step, and what was paid for that is carried onto the instalments, so the lease counts once.
     */
    public LeaseResult confirm(NewLease l) {
        String owner = required(l.owner(), "owner");
        requirePeriod(l.start(), l.end());
        List<PondRef> ponds = requirePonds(l.ponds());
        BigDecimal total = requireTotal(l.total(), l.instalments());
        l.instalments().forEach(i -> requireDueDate(i.dueDate(), l.start()));
        List<String> warnings = new ArrayList<>(overlaps(ponds, l.start(), l.end()));
        l.instalments().stream().map(NewInstalment::dueDate)
                .filter(due -> due.isBefore(l.start()) || due.isAfter(l.end()))
                .forEach(due -> warnings.add("The instalment due on " + day(due) + " is outside the lease's dates"));

        Caller caller = CallerContext.require();
        Lease lease = leases.save(Lease.builder()
                .tenantId(caller.tenantId())
                .owner(owner)
                .acres(requireAcres(l.acres()))
                .ratePerAcre(l.ratePerAcre() == null ? null : Money.positive(l.ratePerAcre()))
                .startDate(l.start())
                .endDate(l.end())
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
        ponds.forEach(pond -> leasePonds.save(LeasePond.builder()
                .tenantId(caller.tenantId()).leaseId(lease.getId()).pondId(pond.id()).pondName(pond.name()).build()));
        String description = ponds.stream().map(PondRef::name).collect(Collectors.joining(", "));
        List<Expense> made = new ArrayList<>();
        for (NewInstalment i : l.instalments()) {
            LeaseInstalment instalment = leaseInstalments.save(LeaseInstalment.builder()
                    .tenantId(caller.tenantId()).leaseId(lease.getId()).build());
            made.add(expenseService.post(expense(i, description, owner), ExpenseSource.LEASE, instalment.getId(),
                    Money.ZERO));
        }
        if (l.replacesExpenseId() != null) {
            warnings.addAll(replaceCopied(l.replacesExpenseId(), owner, total, made));
        }
        return new LeaseResult(lease, warnings);
    }

    /**
     * Gives a lease an earlier last day, and cancels the unpaid instalments due after it that are still to come. A paid
     * one stays; one paid in part stops this, because that money must first be taken back or the rest paid.
     */
    public Lease endEarly(String leaseId, LocalDate end, String reason) {
        String why = ExpenseService.requireReason(reason);
        ExpenseService.requireDate(end);
        Lease lease = leases.lock(leaseId).orElseThrow(NotFoundException::new);
        if (end.isBefore(lease.getStartDate()) || !end.isBefore(lease.lastDay())) {
            throw new BusinessException("The new end must be from " + day(lease.getStartDate()) + " to before "
                    + day(lease.lastDay()));
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate kept = end.isAfter(today) ? end : today;
        Set<String> ids = leaseInstalments.findByLeaseIdIn(List.of(leaseId)).stream()
                .map(LeaseInstalment::getId).collect(Collectors.toSet());
        for (PaidExpense instalment : expenses.latestOf(ExpenseSource.LEASE, ids)) {
            Expense expense = instalment.expense();
            if (!expense.isLive() || !expense.getDate().isAfter(kept)
                    || instalment.paid().compareTo(expense.getAmount()) == 0) {
                continue;
            }
            if (instalment.paid().signum() != 0) {
                throw new BusinessException("The instalment due on " + day(expense.getDate())
                        + " is partly paid. Reverse its payment first, or pay the rest.");
            }
            expenseService.withdraw(expense.getId(), why);
        }
        lease.setEndedOn(end);
        lease.setEndReason(why);
        lease.setEndedAt(clock.instant());
        lease.setEndedBy(CallerContext.require().userName());
        return lease;
    }

    /**
     * Corrects one instalment, and with it the lease's total. Its payments stay with it. An amount of zero says that
     * nothing is owed, which is how a past instalment is taken off.
     *
     * @param shownExpenseId the instalment's expense as the person saw it; another by now means that someone else
     *                       corrected it, and this correction would undo theirs
     */
    public Lease correctInstalment(String instalmentId, String shownExpenseId, NewInstalment replacement,
                                   String reason) {
        LeaseInstalment instalment = leaseInstalments.findById(instalmentId).orElseThrow(NotFoundException::new);
        Lease lease = leases.lock(instalment.getLeaseId()).orElseThrow(NotFoundException::new);
        Expense current = expenses.latestOf(ExpenseSource.LEASE, List.of(instalmentId)).stream()
                .map(PaidExpense::expense).findFirst().orElseThrow(NotFoundException::new);
        if (!current.isLive()) {
            throw new BusinessException("This instalment was cancelled when the lease was ended");
        }
        if (!current.getId().equals(shownExpenseId)) {
            throw new BusinessException("This instalment was changed meanwhile. Close this and look at it again.");
        }
        requireDueDate(replacement.dueDate(), lease.getStartDate());
        if (Money.exact(replacement.amount()).signum() < 0) {
            throw new BusinessException("The amount cannot be less than zero");
        }
        expenseService.replace(current.getId(),
                expense(replacement, current.getDescription(), current.getPayee()), reason);
        return lease;
    }

    private static NewExpense expense(NewInstalment i, String description, String owner) {
        return new NewExpense(i.dueDate(), ExpenseType.LEASE, null, i.amount(), description, owner, i.batchId(),
                i.batchName());
    }

    /**
     * Cancels a copied lease expense and moves its payments onto the instalments, the earliest due first.
     *
     * @return what the farm's figures lose or gain by it
     */
    private List<String> replaceCopied(String expenseId, String owner, BigDecimal total, List<Expense> made) {
        Expense old = expenses.findById(expenseId).orElseThrow(NotFoundException::new);
        if (old.getSource() != ExpenseSource.IMPORT || old.getType() != ExpenseType.LEASE
                || old.getAmount().signum() <= 0) {
            throw new BusinessException("Only a lease expense copied from the farm app can be replaced by a lease");
        }
        if (payments.paidFor(expenseId).compareTo(total) > 0) {
            throw new BusinessException("More was paid for the copied expense than this lease costs");
        }
        String reason = "Replaced by the lease from " + owner;
        String why = reason.length() > ExpenseService.MAX_REASON ? "Replaced by a lease" : reason;
        List<Payment> paid = payments.historyFor(expenseId).stream()
                .filter(payment -> payment.getReversalOf() == null && payment.getReversedById() == null)
                .sorted(Comparator.comparing(Payment::getDate)).toList();
        paid.forEach(payment -> expenseService.reversePayment(payment.getId(), why));
        // Refuses if someone else replaced or paid it meanwhile
        expenseService.withdraw(expenseId, why);

        List<Expense> open = made.stream().sorted(Comparator.comparing(Expense::getDate)).toList();
        int next = 0;
        BigDecimal due = open.getFirst().getAmount();
        for (Payment payment : paid) {
            BigDecimal rest = payment.getAmount();
            while (rest.signum() > 0) {
                if (due.signum() == 0) {
                    due = open.get(++next).getAmount();
                }
                BigDecimal part = rest.min(due);
                expenseService.pay(open.get(next).getId(),
                        new NewPayment(payment.getDate(), payment.getMethod(), part));
                rest = rest.subtract(part);
                due = due.subtract(part);
            }
        }
        List<String> warnings = new ArrayList<>();
        if (old.getAmount().compareTo(total) != 0) {
            warnings.add("The copied expense was ₹" + old.getAmount().toPlainString() + ", and this lease costs ₹"
                    + total.toPlainString());
        }
        if (old.getBatchName() != null && made.stream().noneMatch(expense -> sameBatch(expense, old))) {
            warnings.add("The copied expense belonged to " + old.getBatchName()
                    + ", and no instalment does, so that batch no longer bears this cost");
        }
        return warnings;
    }

    /** By name when either came from a file, which gives no id. */
    private static boolean sameBatch(Expense a, Expense b) {
        return a.getBatchId() != null && b.getBatchId() != null ? a.getBatchId().equals(b.getBatchId())
                : Objects.equals(a.getBatchName(), b.getBatchName());
    }

    /** One warning for each pond that another lease covers on the same dates. */
    private List<String> overlaps(List<PondRef> ponds, LocalDate start, LocalDate end) {
        Map<String, Lease> running = leases.running(start, end).stream()
                .collect(Collectors.toMap(Lease::getId, Function.identity()));
        Set<String> wanted = ponds.stream().map(PondRef::id).collect(Collectors.toSet());
        return leasePonds.findByLeaseIdInOrderByPondNameAscIdAsc(running.keySet()).stream()
                .filter(pond -> wanted.contains(pond.getPondId()))
                .map(pond -> {
                    Lease other = running.get(pond.getLeaseId());
                    return pond.getPondName() + " is also leased from " + other.getOwner() + " from "
                            + day(other.getStartDate()) + " to " + day(other.lastDay());
                })
                .toList();
    }

    /** As the pages write it: 1 Jul 2027. */
    private static String day(LocalDate date) {
        return DAY.format(date);
    }

    private static void requireDueDate(LocalDate due, LocalDate start) {
        ExpenseService.requireDate(due);
        requireWithin(due, start);
    }

    private static void requireWithin(LocalDate date, LocalDate start) {
        if (date.isAfter(start.plusYears(MAX_YEARS))) {
            throw new BusinessException("The year " + date.getYear() + " cannot be right");
        }
    }

    private static void requirePeriod(LocalDate start, LocalDate end) {
        ExpenseService.requireDate(start);
        ExpenseService.requireDate(end);
        if (end.isBefore(start)) {
            throw new BusinessException("The lease cannot end before it starts");
        }
        requireWithin(end, start);
    }

    private static List<PondRef> requirePonds(List<PondRef> ponds) {
        if (ponds == null || ponds.isEmpty()) {
            throw new BusinessException("Choose at least one pond");
        }
        if (ponds.size() > MAX_PONDS) {
            throw new BusinessException("A lease can have at most " + MAX_PONDS + " ponds");
        }
        Set<String> seen = new HashSet<>();
        return ponds.stream().map(pond -> {
            PondRef checked = new PondRef(required(pond.id(), "pond"), required(pond.name(), "pond's name"));
            if (!seen.add(checked.id())) {
                throw new BusinessException(checked.name() + " is listed twice");
            }
            return checked;
        }).toList();
    }

    private static BigDecimal requireAcres(BigDecimal acres) {
        if (acres == null || acres.signum() <= 0 || acres.compareTo(MAX_ACRES) >= 0) {
            throw new BusinessException("The acres must be more than zero and less than " + MAX_ACRES);
        }
        if (acres.stripTrailingZeros().scale() > 3) {
            throw new BusinessException("The acres can have at most three decimals");
        }
        return acres;
    }

    private static BigDecimal requireTotal(BigDecimal total, List<NewInstalment> instalments) {
        BigDecimal agreed = Money.positive(total);
        if (instalments == null || instalments.isEmpty()) {
            throw new BusinessException("Enter at least one instalment");
        }
        if (instalments.size() > MAX_INSTALMENTS) {
            throw new BusinessException("A lease can have at most " + MAX_INSTALMENTS + " instalments");
        }
        BigDecimal sum = instalments.stream().map(i -> Money.positive(i.amount())).reduce(Money.ZERO, BigDecimal::add);
        if (sum.compareTo(agreed) != 0) {
            throw new BusinessException("Instalments must add up to the total. They add up to ₹" + sum.toPlainString()
                    + ", and the total is ₹" + agreed.toPlainString() + ".");
        }
        return agreed;
    }

    private static String required(String value, String what) {
        String text = ExpenseService.text(value, ExpenseService.MAX_TEXT, what);
        if (text == null) {
            throw new BusinessException("The " + what + " is needed");
        }
        return text;
    }
}
