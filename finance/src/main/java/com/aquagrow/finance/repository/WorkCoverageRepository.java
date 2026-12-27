package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.WorkCoverage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface WorkCoverageRepository extends JpaRepository<WorkCoverage, String> {

    boolean existsByEmployeeIdAndMonth(String employeeId, YearMonth month);

    Optional<WorkCoverage> findFirstByEmployeeIdAndMonthGreaterThanEqualOrderByMonthDesc(String employeeId,
                                                                                         YearMonth month);

    List<WorkCoverage> findBySourceIdIn(Collection<String> sourceIds);

    List<WorkCoverage> findBySourceId(String sourceId);

    List<WorkCoverage> findByMonth(YearMonth month);
}
