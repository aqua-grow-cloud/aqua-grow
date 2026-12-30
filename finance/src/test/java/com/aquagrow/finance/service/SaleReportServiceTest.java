package com.aquagrow.finance.service;

import com.aquagrow.finance.dto.SaleFilter;
import com.aquagrow.finance.dto.SalePage;
import com.aquagrow.finance.dto.SaleResponse;
import com.aquagrow.finance.exception.FarmUnavailableException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import com.aquagrow.finance.support.FakeHarvestSales;
import com.aquagrow.finance.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;

import static com.aquagrow.finance.support.FakeHarvestSales.sale;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SaleReportServiceTest {

    private final FakeHarvestSales farm = new FakeHarvestSales();
    private final FarmSales farmSales = new FarmSales();
    /** Already 6 January in India. */
    private final TestClock clock = new TestClock(ZoneId.of("Asia/Kolkata"), Instant.parse("2026-01-05T20:00:00Z"));
    private final SaleReportService service = new SaleReportService(farmSales, clock);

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
        return new SaleFilter(null, null, null, null);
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
    void entriesEndToday() {
        farm.add("t1", sale("today", "2026-01-06", null, "1"), sale("tomorrow", "2026-01-07", null, "1"),
                sale("undated", null, null, "1"));

        assertThat(service.entries(null, null)).extracting(SaleResponse::id).containsExactly("today", "undated");
        assertThat(service.entries(null, java.time.LocalDate.of(2026, 12, 31))).extracting(SaleResponse::id)
                .containsExactly("today");
        // The list, as that of expenses, also shows what is dated later
        assertThat(service.list(everything(), 0, 50).total()).isEqualTo(3);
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
