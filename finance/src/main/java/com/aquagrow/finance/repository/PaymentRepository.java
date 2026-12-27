package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, String> {

    /** Oldest first, and a reversal after its payment even when both have the same time. */
    @Query("""
            select p from Payment p where p.expenseId = :expenseId
            order by p.createdAt, case when p.reversalOf is null then 0 else 1 end, p.id""")
    List<Payment> historyFor(String expenseId);

    /** Every payment that still stands. */
    List<Payment> findByReversalOfIsNullAndReversedByIdIsNull();

    /** What is paid for one expense, reversals taken off. */
    @Query("select coalesce(sum(p.amount), 0) from Payment p where p.expenseId = :expenseId")
    BigDecimal paidFor(String expenseId);

    /** What is paid for the live expenses dated in the period, whenever it was paid. */
    @Query("""
            select coalesce(sum(p.amount), 0) from Payment p where p.expenseId in (
                select e.id from Expense e
                where e.reversalOf is null and e.reversedById is null and e.date between :from and :to
                  and (cast(:batchId as string) is null or e.batchId = :batchId))""")
    BigDecimal paidForPeriod(LocalDate from, LocalDate to, String batchId);
}
