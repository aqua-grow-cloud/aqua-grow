package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.model.Employee;
import com.aquagrow.finance.model.WorkCoverage;
import com.aquagrow.finance.repository.WorkCoverageRepository;
import com.aquagrow.finance.security.CallerContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.List;

/** Sees to it that a worker's month is paid once, by a pay slip or on a bill. The caller holds the worker. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class WorkCoverageService {

    private final WorkCoverageRepository coverage;

    /** @param sourceId the pay slip or bill that pays for the month */
    public void cover(Employee employee, YearMonth month, String sourceId) {
        if (employee.getJoinedOn() != null && employee.getJoinedOn().isAfter(month.atEndOfMonth())) {
            throw new BusinessException(employee.getName() + " joined on " + Dates.text(employee.getJoinedOn())
                    + ", after " + Dates.text(month));
        }
        if (employee.getLeftOn() != null && employee.getLeftOn().isBefore(month.atDay(1))) {
            throw new BusinessException(employee.getName() + " left on " + Dates.text(employee.getLeftOn())
                    + ", before " + Dates.text(month));
        }
        if (coverage.existsByEmployeeIdAndMonth(employee.getId(), month)) {
            throw new BusinessException(employee.getName() + " is already paid or billed for " + Dates.text(month));
        }
        coverage.save(WorkCoverage.builder()
                .tenantId(CallerContext.require().tenantId())
                .employeeId(employee.getId())
                .month(month)
                .sourceId(sourceId)
                .build());
    }

    /**
     * Lets the months of a cancelled pay slip or bill be paid again.
     *
     * @return whether it covered any
     */
    public boolean release(String sourceId) {
        List<WorkCoverage> covered = coverage.findBySourceId(sourceId);
        coverage.deleteAll(covered);
        // Before any new row for the same month, which Hibernate would otherwise insert first
        coverage.flush();
        return !covered.isEmpty();
    }
}
