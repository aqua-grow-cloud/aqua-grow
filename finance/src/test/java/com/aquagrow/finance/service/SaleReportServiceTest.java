package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.PaidSale;
import com.aquagrow.finance.dto.SaleFilter;
import com.aquagrow.finance.dto.SalePage;
import com.aquagrow.finance.dto.SaleResponse;
import com.aquagrow.finance.dto.SaleTotals;
import com.aquagrow.finance.exception.FarmUnavailableException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.SaleStatus;
import com.aquagrow.finance.repository.SalePaymentRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.support.FakeHarvestSales;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.aquagrow.finance.support.FakeHarvestSales.sale;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SaleReportServiceTest {

    private final FakeHarvestSales farm = new FakeHarvestSales();
    private final FarmSales farmSales = new FarmSales();
    private final SalePaymentRepository payments = mock(SalePaymentRepository.class);
    private final SaleReportService service = new SaleReportService(farmSales, payments);

    @BeforeEach
    void signIn() {
        CallerContext.set(new Caller("t1", null, "ravi"));
        farmSales.connect(farm);
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private static SaleFilter everything() {
        return new SaleFilter(null, null, null, null, null, false);
    }

    @Test
    void salesOfOneDayAndUndatedOnesAreOrderedById() {
        farm.add("t1", sale("d", null, null, "1"), sale("b", "2026-01-05", null, "1"), sale("c", null, null, "1"),
                sale("a", "2026-01-05", null, "1"));

        assertThat(service.list(everything(), 0, 50).items()).extracting(SaleResponse::id)
                .containsExactly("a", "b", "c", "d");
    }

    @Test
    void aPageBeyondTheEndIsEmptyButKeepsTheTotals() {
        farm.add("t1", sale("a", "2026-01-05", null, "10.25"));

        SalePage page = service.list(everything(), Integer.MAX_VALUE, 200);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isOne();
        assertThat(page.totals().sold()).isEqualByComparingTo(new BigDecimal("10.25"));
    }

    @Test
    void theTotalsHaveTwoDecimalsAlsoWhenNothingMatches() {
        SalePage page = service.list(everything(), 0, 50);

        assertThat(page.totals()).isEqualTo(new SaleTotals(new BigDecimal("0.00"), new BigDecimal("0.00"),
                new BigDecimal("0.00")));
    }

    @Test
    void theStatusAndOpenFiltersFollowFromThePayments() {
        farm.add("t1", sale("unpaid", "2026-01-04", null, "10.00"), sale("part", "2026-01-03", null, "10.00"),
                sale("paid", "2026-01-02", null, "10.00"), sale("over", "2026-01-01", null, "10.00"));
        when(payments.paidPerHarvest()).thenReturn(List.of(paid("part", "4.00"), paid("paid", "10.00"),
                paid("over", "12.00"), paid("gone", "99.00")));

        assertThat(ids(null, true)).containsExactly("unpaid", "part");
        assertThat(ids(SaleStatus.PAID, false)).containsExactly("paid");
        assertThat(ids(SaleStatus.OVERPAID, false)).containsExactly("over");
        assertThat(ids(SaleStatus.PAID, true)).isEmpty();
        assertThat(service.list(everything(), 0, 1).totals()).isEqualTo(new SaleTotals(new BigDecimal("40.00"),
                new BigDecimal("26.00"), new BigDecimal("16.00")));
    }

    private static PaidSale paid(String harvestId, String amount) {
        return new PaidSale(harvestId, new BigDecimal(amount));
    }

    private List<String> ids(SaleStatus status, boolean open) {
        return service.list(new SaleFilter(null, null, null, null, status, open), 0, 50).items().stream()
                .map(SaleResponse::id).toList();
    }

    @Test
    void entriesCountEveryHarvestOnItsOwnDateEvenALaterOne() {
        farm.add("t1", sale("past", "2026-01-05", null, "1"), sale("future", "2999-01-07", null, "1"),
                sale("undated", null, null, "1"));

        assertThat(service.entries(null, null)).extracting(SaleResponse::id)
                .containsExactly("future", "past", "undated");
        assertThat(service.entries(LocalDate.of(2026, 1, 1), null)).extracting(SaleResponse::id)
                .containsExactly("future", "past");
        assertThat(service.entries(null, LocalDate.of(2999, 12, 31))).extracting(SaleResponse::id)
                .containsExactly("future", "past");
    }

    @Test
    void oneHarvestIsFoundOnlyInTheCallersCompany() {
        farm.add("t1", sale("mine", "2026-01-05", null, "1"));
        farm.add("t2", sale("theirs", "2026-01-05", null, "1"));

        assertThat(farmSales.require("mine").id()).isEqualTo("mine");
        assertThatThrownBy(() -> farmSales.require("theirs")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void aFarmThatIsNotThereIsNotAnEmptyList() {
        farmSales.connect(null);
        assertThatThrownBy(farmSales::all).isInstanceOf(FarmUnavailableException.class);
        assertThatThrownBy(() -> farmSales.require("mine")).isInstanceOf(FarmUnavailableException.class);

        farm.fail(new IllegalStateException("away"));
        farmSales.connect(farm);
        assertThatThrownBy(farmSales::all).isInstanceOf(FarmUnavailableException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> farmSales.require("mine")).isInstanceOf(FarmUnavailableException.class);
    }
}
