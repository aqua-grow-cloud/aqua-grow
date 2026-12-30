package com.aquagrow.finance.repository;

import com.aquagrow.finance.dto.PaidSale;
import com.aquagrow.finance.model.SalePayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface SalePaymentRepository extends JpaRepository<SalePayment, String> {

    /** Every harvest that ever had a payment, also one whose payments were all reversed. */
    @Query("""
            select new com.aquagrow.finance.dto.PaidSale(p.harvestId, sum(p.amount)) from SalePayment p
            group by p.harvestId""")
    List<PaidSale> paidPerHarvest();

    /** What is paid for one harvest, reversals taken off. */
    @Query("select coalesce(sum(p.amount), 0) from SalePayment p where p.harvestId = :harvestId")
    BigDecimal paidFor(String harvestId);

    /** What buyers paid in the period, whenever the harvest was. */
    @Query("select coalesce(sum(p.amount), 0) from SalePayment p where p.date between :from and :to")
    BigDecimal receivedBetween(LocalDate from, LocalDate to);

    /** Oldest first, and a reversal after its payment even when both have the same time. */
    @Query("""
            select p from SalePayment p where p.harvestId = :harvestId
            order by p.createdAt, case when p.reversalOf is null then 0 else 1 end, p.id""")
    List<SalePayment> historyFor(String harvestId);

    /** Every payment that still stands. */
    List<SalePayment> findByReversalOfIsNullAndReversedByIdIsNull();

    /** Whether a payment on the company's harvest still stands. Names the company: the farm asks with no caller bound. */
    boolean existsByTenantIdAndHarvestIdAndReversalOfIsNullAndReversedByIdIsNull(String tenantId, String harvestId);

    /**
     * Makes another write for the same harvest wait until this one has committed or failed. The harvest has no row
     * here to hold.
     */
    @Query(value = "select cast(pg_advisory_xact_lock(hashtextextended(:name, 0)) as text)", nativeQuery = true)
    String holdHarvest(String name);
}
