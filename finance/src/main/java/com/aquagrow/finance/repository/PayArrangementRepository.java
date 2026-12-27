package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.PayArrangement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

@Repository
public interface PayArrangementRepository extends JpaRepository<PayArrangement, String> {

    Optional<PayArrangement> findFirstByEmployeeIdAndFromMonthLessThanEqualOrderByFromMonthDesc(String employeeId,
                                                                                               YearMonth month);

    Optional<PayArrangement> findByEmployeeIdAndFromMonth(String employeeId, YearMonth month);

    List<PayArrangement> findAllByOrderByFromMonthAsc();
}
