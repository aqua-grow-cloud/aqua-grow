package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.TodoResponse;
import com.aquagrow.finance.dto.TodoResponse.Kind;
import com.aquagrow.finance.model.Lease;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.service.LeaseService.NewInstalment;
import com.aquagrow.finance.service.LeaseService.NewLease;
import com.aquagrow.finance.service.LeaseService.PondRef;
import com.aquagrow.finance.service.ServiceBillService.BillLine;
import com.aquagrow.finance.service.ServiceBillService.NewBill;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@Import({TodoService.class, LeaseService.class})
class TodoServiceTest extends PayTestBase {

    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);

    @Autowired TodoService todos;
    @Autowired LeaseService leases;

    /** The months of what is waiting. */
    private List<YearMonth> months(Kind kind) {
        return todos.list().stream().filter(todo -> todo.kind() == kind).map(TodoResponse::month).toList();
    }

    private List<TodoResponse> leasesEnding() {
        return todos.list().stream().filter(todo -> todo.kind() == Kind.LEASE_ENDING).toList();
    }

    private Lease lease(LocalDate start, LocalDate end, String... ponds) {
        return leases.confirm(new NewLease("K. Rao", Arrays.stream(ponds).map(p -> new PondRef(p, "Pond " + p)).toList(),
                money("10"), null, money("1000"), start, end,
                List.of(new NewInstalment(start, money("1000"), null, null)), null)).lease();
    }

    private void bill(String companyId, YearMonth month, String... workers) {
        bills.confirm(new NewBill(companyId, month,
                Arrays.stream(workers).map(id -> new BillLine(id, money("20000"))).toList(), null, null, null, null));
    }

    private String joined(String name, LocalDate day, String companyId) {
        return employees.create(details(name, day, null), companyId).getId();
    }

    @Test
    void aFarmWithNothingToDoHasAnEmptyList() {
        assertThat(todos.list()).isEmpty();
    }

    @Test
    void payIsWaitingUntilEveryDirectWorkerIsPaid() {
        String ravi = joined("Ravi", DEC_1, null);
        String sita = joined("Sita", DEC_1, null);

        assertThat(todos.list()).extracting(TodoResponse::kind, TodoResponse::month, TodoResponse::workers)
                .containsExactly(tuple(Kind.PAY_NOT_CONFIRMED, DEC, 2));

        pay.confirm(DEC, List.of(line(ravi, "40000", "0", "0")), null, null, null);
        assertThat(todos.list()).extracting(TodoResponse::workers).containsExactly(1);

        pay.confirm(DEC, List.of(line(sita, "40000", "0", "0")), null, null, null);
        assertThat(todos.list()).isEmpty();
    }

    @Test
    void aBillIsWaitingForEachCompanyUntilItIsEntered() {
        String a = companies.create("A Services", null).getId();
        String b = companies.create("B Services", null).getId();
        String ravi = joined("Ravi", DEC_1, a);
        joined("Absent", DEC_1, a);
        joined("Sita", DEC_1, b);

        assertThat(todos.list()).extracting(TodoResponse::kind, TodoResponse::month, TodoResponse::companyName)
                .containsExactly(tuple(Kind.BILL_MISSING, DEC, "A Services"),
                        tuple(Kind.BILL_MISSING, DEC, "B Services"));

        // One bill is enough: a worker who was away is not on it
        bill(a, DEC, ravi);
        assertThat(todos.list()).extracting(TodoResponse::companyName).containsExactly("B Services");
    }

    @Test
    void aCancelledBillIsWaitingAgain() {
        String a = companies.create("A Services", null).getId();
        bill(a, DEC, joined("Ravi", DEC_1, a));
        bills.cancel(billReports.list().getFirst().id(), "Wrong");

        assertThat(months(Kind.BILL_MISSING)).containsExactly(DEC);
    }

    @ParameterizedTest
    @CsvSource({"2026-12-24, 2026-11", "2026-12-25, 2026-11 2026-12", "2027-01-01, 2026-12", "2027-01-24, 2026-12"})
    void aMonthIsWaitingFromIts25thUntilTheNextOnesDoes(String today, String expected) {
        worker("Ravi");
        today(today);

        assertThat(months(Kind.PAY_NOT_CONFIRMED))
                .containsExactlyElementsOf(Arrays.stream(expected.split(" ")).map(YearMonth::parse).toList());
    }

    @ParameterizedTest
    @CsvSource({"2026-11-30, 0", "2026-12-01, 1", "2026-12-31, 1", "2027-01-01, 0"})
    void aLeaseIsWaitingInItsLast30Days(String today, int waiting) {
        lease(LocalDate.of(2026, 1, 1), DEC_31, "1", "2");
        today(today);

        assertThat(leasesEnding()).hasSize(waiting);
    }

    @Test
    void aLeaseNamesThePondsThatAreNotRentedForLonger() {
        Lease old = lease(LocalDate.of(2026, 1, 1), DEC_31, "1", "2");
        assertThat(leasesEnding()).extracting(TodoResponse::leaseId, TodoResponse::ponds, TodoResponse::endsOn)
                .containsExactly(tuple(old.getId(), List.of("Pond 1", "Pond 2"), DEC_31));

        lease(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), "1");
        assertThat(leasesEnding()).extracting(TodoResponse::ponds).containsExactly(List.of("Pond 2"));

        lease(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), "2");
        assertThat(leasesEnding()).isEmpty();
    }

    @Test
    void aLeaseThatSomeoneEndedEarlyIsNotWaiting() {
        Lease lease = lease(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 6, 30), "1");
        leases.endEarly(lease.getId(), DEC_31, "Sold");

        assertThat(leasesEnding()).isEmpty();
    }

    @Test
    void aBranchSeesOnlyItsLeases() {
        CallerContext.set(new Caller("t1", "main", "ravi"));
        worker("Ravi");
        lease(LocalDate.of(2026, 1, 1), DEC_31, "1");

        assertThat(todos.list()).extracting(TodoResponse::kind).containsExactly(Kind.LEASE_ENDING);
    }
}
