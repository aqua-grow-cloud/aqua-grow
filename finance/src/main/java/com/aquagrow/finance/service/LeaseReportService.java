package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.ExpenseResponse;
import com.aquagrow.finance.dto.InstalmentResponse;
import com.aquagrow.finance.dto.LeaseResponse;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.ExpenseSource;
import com.aquagrow.finance.model.ExpenseStatus;
import com.aquagrow.finance.model.Lease;
import com.aquagrow.finance.model.LeaseInstalment;
import com.aquagrow.finance.model.LeasePond;
import com.aquagrow.finance.model.LeaseStatus;
import com.aquagrow.finance.repository.ExpenseRepository;
import com.aquagrow.finance.repository.LeaseInstalmentRepository;
import com.aquagrow.finance.repository.LeasePondRepository;
import com.aquagrow.finance.repository.LeaseRepository;
import com.aquagrow.finance.service.LeaseService.PondRef;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The farm's leases, with what each costs and what is paid, read from the expenses of its instalments. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LeaseReportService {

    private final LeaseRepository leases;
    private final LeasePondRepository ponds;
    private final LeaseInstalmentRepository instalments;
    private final ExpenseRepository expenses;
    private final Clock clock;

    /** Every lease, the latest start first. */
    public List<LeaseResponse> list() {
        return describe(leases.findAllByOrderByStartDateDescCreatedAtDescIdDesc());
    }

    public LeaseResponse detail(String id) {
        return describe(List.of(leases.findById(id).orElseThrow(NotFoundException::new))).getFirst();
    }

    private List<LeaseResponse> describe(List<Lease> found) {
        LocalDate today = LocalDate.now(clock);
        List<String> ids = found.stream().map(Lease::getId).toList();
        Map<String, List<LeasePond>> pondsOf = ponds.findByLeaseIdInOrderByPondNameAscIdAsc(ids).stream()
                .collect(Collectors.groupingBy(LeasePond::getLeaseId));
        Map<String, String> leaseOf = instalments.findByLeaseIdIn(ids).stream()
                .collect(Collectors.toMap(LeaseInstalment::getId, LeaseInstalment::getLeaseId));
        // They come in the order of their dates, which grouping keeps
        Map<String, List<InstalmentResponse>> instalmentsOf = expenses
                .latestOf(ExpenseSource.LEASE, leaseOf.keySet()).stream()
                .map(e -> new InstalmentResponse(e.expense().getSourceId(),
                        ExpenseResponse.of(e.expense(), e.paid(), today)))
                .collect(Collectors.groupingBy(i -> leaseOf.get(i.id())));
        return found.stream()
                .map(lease -> describe(lease, pondsOf.getOrDefault(lease.getId(), List.of()),
                        instalmentsOf.getOrDefault(lease.getId(), List.of()), today))
                .toList();
    }

    private static LeaseResponse describe(Lease lease, List<LeasePond> ponds, List<InstalmentResponse> instalments,
                                          LocalDate today) {
        return new LeaseResponse(lease.getId(), lease.getOwner(),
                ponds.stream().map(pond -> new PondRef(pond.getPondId(), pond.getPondName())).toList(),
                lease.getAcres(), lease.getRatePerAcre(), lease.getStartDate(), lease.lastDay(), lease.getEndReason(),
                lease.getEndedBy(), LeaseStatus.of(lease, today), sum(instalments, ExpenseResponse::amount),
                sum(instalments, ExpenseResponse::settled), sum(instalments, ExpenseResponse::due), instalments,
                lease.getCreatedAt(), lease.getCreatedBy());
    }

    private static BigDecimal sum(List<InstalmentResponse> instalments, Function<ExpenseResponse, BigDecimal> what) {
        return instalments.stream().map(InstalmentResponse::expense)
                .filter(expense -> expense.status() != ExpenseStatus.CANCELLED)
                .map(what).reduce(Money.ZERO, BigDecimal::add);
    }
}
