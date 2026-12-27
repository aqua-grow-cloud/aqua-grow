package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.PayMonthLine;
import com.aquagrow.finance.dto.TodoResponse;
import com.aquagrow.finance.model.Lease;
import com.aquagrow.finance.model.LeasePond;
import com.aquagrow.finance.repository.LeasePondRepository;
import com.aquagrow.finance.repository.LeaseRepository;
import com.aquagrow.finance.security.CallerContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** What the farm still has to do. Worked out each time, so that it is gone once it is done. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TodoService {

    private static final int DAYS_BEFORE_A_LEASE_ENDS = 30;

    /** From this day on, a month's pay and bills are waiting; before it, those of the month before. */
    private static final int MONTH_CLOSES_ON = 25;

    private final LeaseRepository leases;
    private final LeasePondRepository leasePonds;
    private final PayReportService payReports;
    private final Clock clock;

    /** Leases first, then the months, the earliest first. A branch has no pay and no bills. */
    public List<TodoResponse> list() {
        LocalDate today = LocalDate.now(clock);
        List<TodoResponse> found = new ArrayList<>(leasesEnding(today));
        if (!CallerContext.require().isBranch()) {
            YearMonth now = YearMonth.from(today);
            found.addAll(waitingIn(now.minusMonths(1)));
            if (today.getDayOfMonth() >= MONTH_CLOSES_ON) {
                found.addAll(waitingIn(now));
            }
        }
        return found;
    }

    /** Leases that soon end, with those of their ponds that no other lease covers for longer. */
    private List<TodoResponse> leasesEnding(LocalDate today) {
        List<Lease> current = leases.running(today, LocalDate.of(9999, 12, 31));
        Map<String, List<LeasePond>> pondsOf = leasePonds
                .findByLeaseIdInOrderByPondNameAscIdAsc(current.stream().map(Lease::getId).toList()).stream()
                .collect(Collectors.groupingBy(LeasePond::getLeaseId));
        Map<String, LocalDate> rentedUntil = new HashMap<>();
        for (Lease lease : current) {
            for (LeasePond pond : pondsOf.getOrDefault(lease.getId(), List.of())) {
                rentedUntil.merge(pond.getPondId(), lease.lastDay(), (a, b) -> a.isAfter(b) ? a : b);
            }
        }
        return current.stream()
                .filter(lease -> lease.getEndedOn() == null)
                .filter(lease -> !lease.getEndDate().isAfter(today.plusDays(DAYS_BEFORE_A_LEASE_ENDS)))
                .sorted(Comparator.comparing(Lease::getEndDate).thenComparing(Lease::getId))
                .map(lease -> TodoResponse.leaseEnding(lease.getId(),
                        pondsOf.getOrDefault(lease.getId(), List.of()).stream()
                                .filter(pond -> !rentedUntil.get(pond.getPondId()).isAfter(lease.getEndDate()))
                                .map(LeasePond::getPondName).toList(),
                        lease.getEndDate()))
                .filter(todo -> !todo.ponds().isEmpty())
                .toList();
    }

    private List<TodoResponse> waitingIn(YearMonth month) {
        List<PayMonthLine> lines = payReports.month(month);
        List<TodoResponse> found = new ArrayList<>(lines.stream()
                .filter(line -> line.companyId() != null)
                .collect(Collectors.groupingBy(PayMonthLine::companyId)).values().stream()
                // One bill is enough: a worker who was away is not on it
                .filter(workers -> workers.stream().noneMatch(PayMonthLine::covered))
                .map(List::getFirst)
                .sorted(Comparator.comparing(PayMonthLine::companyName).thenComparing(PayMonthLine::companyId))
                .map(line -> TodoResponse.billMissing(line.companyId(), line.companyName(), month))
                .toList());
        long unpaid = lines.stream().filter(line -> line.companyId() == null && !line.covered()).count();
        if (unpaid > 0) {
            found.add(TodoResponse.payNotConfirmed(month, Math.toIntExact(unpaid)));
        }
        return found;
    }
}
