package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.EmployeeResponse;
import com.aquagrow.finance.model.PayKind;
import com.aquagrow.finance.model.ServiceCompany;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmployeeServiceTest extends PayTestBase {

    private EmployeeResponse now(String id) {
        return payReports.employees().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void aWorkerIsPaidDirectlyUntilArrangedOtherwiseFromAMonth() {
        String ravi = worker("Ravi");
        ServiceCompany company = companies.create("Sample Services", "98480");
        employees.arrange(ravi, JAN, company.getId());

        assertThat(employees.arrangementFor(ravi, DEC).getKind()).isEqualTo(PayKind.DIRECT);
        assertThat(employees.arrangementFor(ravi, JAN).getServiceCompanyId()).isEqualTo(company.getId());
        assertThat(employees.arrangementFor(ravi, YearMonth.of(2028, 5)).getKind())
                .isEqualTo(PayKind.SERVICE_COMPANY);
        assertThat(now(ravi).arrangements()).singleElement()
                .satisfies(a -> assertThat(a.companyName()).isEqualTo("Sample Services"));

        // The same month again replaces the choice
        employees.arrange(ravi, JAN, null);
        assertThat(employees.arrangementFor(ravi, JAN).getKind()).isEqualTo(PayKind.DIRECT);
        assertThat(now(ravi).arrangements()).hasSize(1);
    }

    @Test
    void aWorkerCanBeThroughACompanyFromTheStart() {
        String id = worker("Meena", companies.create("Sample Services", null).getId());
        assertThat(employees.arrangementFor(id, YearMonth.of(2020, 1)).getKind()).isEqualTo(PayKind.SERVICE_COMPANY);
        assertThatThrownBy(() -> worker("X", "no-such-company")).hasMessage("Not found");
    }

    @Test
    void howAWorkerIsPaidCannotChangeForAMonthAlreadyPaid() {
        String ravi = worker("Ravi");
        pay.confirm(DEC, List.of(line(ravi, "40000", "0", "0")), null, null, null);
        String company = companies.create("Sample Services", null).getId();

        assertThatThrownBy(() -> employees.arrange(ravi, NOV, company)).hasMessageContaining("December 2026");
        employees.arrange(ravi, JAN, company);
    }

    @Test
    void detailsAreChangedUnlessSomeoneElseChangedThem() {
        String ravi = worker("Ravi");
        long seen = now(ravi).version();
        employees.update(ravi, seen, details("Ravi K", LocalDate.of(2020, 1, 5), null));
        assertThat(now(ravi).name()).isEqualTo("Ravi K");
        assertThatThrownBy(() -> employees.update(ravi, seen, details("Ravi", null, null)))
                .hasMessageContaining("changed meanwhile");
    }

    @Test
    void wrongDetailsAreRefused() {
        assertThatThrownBy(() -> worker(" ")).hasMessageContaining("name");
        assertThatThrownBy(() -> employees.create(details("R", DEC_27, DEC_1), null)).hasMessageContaining("last day");
        assertThatThrownBy(() -> companies.create(" ", null)).hasMessageContaining("name");
        companies.create("Sample Services", null);
        assertThatThrownBy(() -> companies.create(" sample services", null)).hasMessageContaining("already");
        String ravi = worker("Ravi");
        assertThatThrownBy(() -> employees.arrange(ravi, null, null)).hasMessageContaining("month");
        assertThatThrownBy(() -> employees.arrange(ravi, YearMonth.of(2072, 1), null)).hasMessageContaining("2072");
    }
}
