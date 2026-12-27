package com.aquagrow.finance.repository;

import com.aquagrow.finance.dto.Totals;
import com.aquagrow.finance.model.Expense;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface ExpenseRepository extends JpaRepository<Expense, String>, JpaSpecificationExecutor<Expense> {

    @Query("""
            select new com.aquagrow.finance.dto.Totals(sum(e.amount), sum(e.recoveredAmount)) from Expense e
            where e.date between :from and :to
              and (cast(:batchId as string) is null or e.batchId = :batchId)""")
    Totals totals(LocalDate from, LocalDate to, String batchId);

    @Query("""
            select e from Expense e
            where e.date between :from and :to
              and (cast(:batchId as string) is null or e.batchId = :batchId)
            order by e.date, e.createdAt, e.id""")
    List<Expense> entries(LocalDate from, LocalDate to, String batchId);
}
