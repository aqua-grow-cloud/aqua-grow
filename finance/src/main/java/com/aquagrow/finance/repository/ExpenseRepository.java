package com.aquagrow.finance.repository;

import com.aquagrow.finance.dto.PaidExpense;
import com.aquagrow.finance.dto.Totals;
import com.aquagrow.finance.model.Expense;
import com.aquagrow.finance.model.ExpenseSource;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The totals and entries take live expenses only. A corrected expense and its reversal cancel out on the same date,
 * so leaving both out gives the net.
 */
@Repository
public interface ExpenseRepository extends JpaRepository<Expense, String>, JpaSpecificationExecutor<Expense> {

    @Query("""
            select new com.aquagrow.finance.dto.Totals(sum(e.amount), sum(e.recoveredAmount)) from Expense e
            where e.reversalOf is null and e.reversedById is null and e.date between :from and :to
              and (cast(:batchId as string) is null or e.batchId = :batchId)""")
    Totals totals(LocalDate from, LocalDate to, String batchId);

    @Query("""
            select new com.aquagrow.finance.dto.PaidExpense(e,
                (select coalesce(sum(p.amount), 0) from Payment p where p.expenseId = e.id))
            from Expense e
            where e.reversalOf is null and e.reversedById is null and e.date between :from and :to
              and (cast(:batchId as string) is null or e.batchId = :batchId)
            order by e.date, e.createdAt, e.id""")
    List<PaidExpense> entries(LocalDate from, LocalDate to, String batchId);

    @Query("""
            select new com.aquagrow.finance.dto.PaidExpense(e,
                (select coalesce(sum(p.amount), 0) from Payment p where p.expenseId = e.id))
            from Expense e where e.id in :ids""")
    List<PaidExpense> withPaid(Collection<String> ids);

    /** Holds the expense until the transaction ends, so that its payments and corrections happen one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Expense e where e.id = :id")
    Optional<Expense> lock(String id);

    /**
     * What each of these records made, as it stands: a corrected expense only as its latest version, a cancelled one as
     * it was.
     */
    @Query("""
            select new com.aquagrow.finance.dto.PaidExpense(e,
                (select coalesce(sum(p.amount), 0) from Payment p where p.expenseId = e.id))
            from Expense e
            where e.source = :source and e.sourceId in :sourceIds and e.reversalOf is null
              and not exists (select r.id from Expense r where r.replacesId = e.id)
            order by e.date, e.createdAt, e.id""")
    List<PaidExpense> latestOf(ExpenseSource source, Collection<String> sourceIds);

    /** Whether any expense of this imported file, or a correction of one, still counts. */
    @Query("""
            select count(e) > 0 from Expense e
            where e.source = com.aquagrow.finance.model.ExpenseSource.IMPORT and e.sourceId = :fileId
              and e.reversalOf is null and e.reversedById is null""")
    boolean isImported(String fileId);

    /** Makes a second import of the same file wait until the first has committed or failed. */
    @Query(value = "select cast(pg_advisory_xact_lock(hashtextextended(:name, 0)) as text)", nativeQuery = true)
    String holdImport(String name);

    Optional<Expense> findByReplacesId(String replacesId);
}
