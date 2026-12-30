package com.aquagrow.finance.service;

import com.aquagrow.finance.contract.HarvestSale;
import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.PaymentMethod;
import com.aquagrow.finance.model.SalePayment;
import com.aquagrow.finance.repository.SalePaymentRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.ExpenseService.NewPayment;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * What buyers paid for harvests. Writes for one harvest happen one at a time, so what is owed cannot be paid twice.
 * Nothing is deleted: a mistake is reversed, and stays in the history.
 * <p>
 * The harvests are the farm's. Callers read them from {@link FarmSales} before calling, never inside this transaction.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class SalePaymentService {

    private static final int MAX_AT_ONCE = 100;

    private final SalePaymentRepository payments;
    private final ExpenseService expenses;
    private final EntityManager entityManager;
    private final Clock clock;

    /** Records money a buyer paid, or money given back on an overpaid harvest. It cannot be more than is owed. */
    public SalePayment pay(HarvestSale sale, NewPayment p) {
        BigDecimal amount = Money.exact(p.amount());
        expenses.requirePayable(p.date(), p.method());
        hold(sale.id());
        BigDecimal owed = owed(sale);
        if (owed.signum() == 0) {
            throw new BusinessException("Nothing is owed for this harvest");
        }
        if (amount.signum() != owed.signum()) {
            throw new BusinessException(owed.signum() > 0 ? "The amount must be more than zero"
                    : "This harvest is overpaid, so the amount must be less than zero");
        }
        if (!Money.isPartOf(amount, owed)) {
            throw new BusinessException(owed.signum() > 0 ? "Only ₹" + owed.toPlainString() + " is owed"
                    : "Only ₹" + owed.negate().toPlainString() + " can be given back");
        }
        return save(sale.id(), p.date(), p.method(), amount);
    }

    /**
     * Records for each harvest one payment of all that is owed for it: all of them, or none.
     *
     * @param date          of every payment, or null for each harvest's own
     * @param expectedTotal what the caller saw as owed; another sum records nothing
     * @return the payments in the order of the harvests' ids, not as given
     */
    public List<SalePayment> payInFull(List<HarvestSale> sales, PaymentMethod method, LocalDate date,
                                       BigDecimal expectedTotal) {
        if (sales.isEmpty() || sales.size() > MAX_AT_ONCE) {
            throw new BusinessException("Choose 1 to " + MAX_AT_ONCE + " harvests");
        }
        if (sales.stream().map(HarvestSale::id).distinct().count() < sales.size()) {
            throw new BusinessException("A harvest is chosen twice");
        }
        for (HarvestSale sale : sales) {
            if (sale.amount().signum() == 0) {
                throw new BusinessException("One of these harvests has no value yet");
            }
            if (date == null && sale.date() == null) {
                throw new BusinessException("A harvest has no date. Choose one date for all.");
            }
            expenses.requirePayable(date == null ? sale.date() : date, method);
        }
        BigDecimal expected = Money.positive(expectedTotal);
        // Always in the same order, so that two groups with harvests in common cannot wait for each other
        List<HarvestSale> ordered = sales.stream().sorted(Comparator.comparing(HarvestSale::id)).toList();
        ordered.forEach(sale -> hold(sale.id()));
        List<BigDecimal> owed = ordered.stream().map(this::owed).toList();
        if (owed.stream().anyMatch(amount -> amount.signum() <= 0)) {
            throw new BusinessException("One of these harvests was just paid. Refresh and try again.");
        }
        if (owed.stream().reduce(Money.ZERO, BigDecimal::add).compareTo(expected) != 0) {
            throw new BusinessException("What is owed has changed. Refresh and try again.");
        }
        return IntStream.range(0, ordered.size()).mapToObj(i -> {
            HarvestSale sale = ordered.get(i);
            return save(sale.id(), date == null ? sale.date() : date, method, owed.get(i));
        }).toList();
    }

    /** Takes a payment back, on its original date. What is left as paid cannot be less than nothing. */
    public SalePayment reverse(String paymentId, String reason) {
        String why = ExpenseService.requireReason(reason);
        SalePayment payment = payments.findById(paymentId).orElseThrow(NotFoundException::new);
        hold(payment.getHarvestId());
        // It may have been reversed while this waited
        entityManager.flush();
        entityManager.refresh(payment);
        if (payment.getReversalOf() != null || payment.getReversedById() != null) {
            throw new BusinessException("This payment was already reversed");
        }
        if (payments.paidFor(payment.getHarvestId()).compareTo(payment.getAmount()) < 0) {
            throw new BusinessException("Reverse the money given back first");
        }
        Caller caller = CallerContext.require();
        SalePayment reversal = payments.save(SalePayment.builder()
                .tenantId(caller.tenantId())
                .harvestId(payment.getHarvestId())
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

    private void hold(String harvestId) {
        payments.holdHarvest("sale:" + CallerContext.require().tenantId() + ":" + harvestId);
    }

    private BigDecimal owed(HarvestSale sale) {
        return sale.amount().subtract(payments.paidFor(sale.id()));
    }

    private SalePayment save(String harvestId, LocalDate date, PaymentMethod method, BigDecimal amount) {
        Caller caller = CallerContext.require();
        return payments.save(SalePayment.builder()
                .tenantId(caller.tenantId())
                .harvestId(harvestId)
                .date(date)
                .method(method)
                .amount(amount)
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
    }
}
