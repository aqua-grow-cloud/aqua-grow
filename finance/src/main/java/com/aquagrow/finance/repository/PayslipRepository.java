package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.Payslip;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.YearMonth;
import java.util.List;

@Repository
public interface PayslipRepository extends JpaRepository<Payslip, String> {

    /** The latest month first. */
    @Query("""
            select p from Payslip p
            where (cast(:employeeId as string) is null or p.employeeId = :employeeId)
              and p.month between :from and :to
            order by p.month desc, p.createdAt desc, p.id""")
    List<Payslip> find(String employeeId, YearMonth from, YearMonth to);
}
