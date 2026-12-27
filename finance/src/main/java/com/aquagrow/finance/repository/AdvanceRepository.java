package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.Advance;
import com.aquagrow.finance.dto.Balance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public interface AdvanceRepository extends JpaRepository<Advance, String> {

    /** What a worker still owes, of what was given before or since the switchover. */
    @Query("""
            select coalesce(sum(a.amount), 0) from Advance a
            where a.employeeId = :employeeId and a.preSwitchover = :preSwitchover""")
    BigDecimal balance(String employeeId, boolean preSwitchover);

    @Query("select new com.aquagrow.finance.dto.Balance(a.employeeId, sum(a.amount)) from Advance a group by a.employeeId")
    List<Balance> balances();

    List<Advance> findByEmployeeIdOrderByCreatedAtDescIdDesc(String employeeId);

    List<Advance> findByPayslipIdAndReversalOfIsNullAndReversedByIdIsNull(String payslipId);
}
