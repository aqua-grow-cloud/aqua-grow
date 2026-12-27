package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.AccessApproval;
import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.dto.DrawRequest;
import com.aquagrow.warehouse.dto.DrawRequest.Line;
import com.aquagrow.warehouse.dto.DrawResult;
import com.aquagrow.warehouse.dto.UsageRow;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.repository.StockItemRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.support.PostgresTest;
import com.aquagrow.warehouse.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@PostgresTest
@Import({UsageService.class, DrawService.class, ReservationService.class, AccessService.class, LateEntry.class,
        CompanyService.class, StockService.class, IdempotencyService.class, TestClock.Config.class})
class UsageServiceTest {

    private static final Caller OPERATOR = new Caller("operator", "operator", "Warehouse", true, false);
    private static final Caller C1 = new Caller("c1", "c1", "Blue Farm", false, false);
    private static final Caller C1_BRANCH = new Caller("c1-north", "c1", "Blue Farm", false, false);
    private static final Caller C2 = new Caller("c2", "c2", "Green Farm", false, false);

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);
    private static final LocalDate NOVEMBER = LocalDate.of(2026, 11, 30);
    private static final LocalDate DECEMBER = LocalDate.of(2026, 12, 1);
    private static final YearMonth NOV = YearMonth.of(2026, 11);
    private static final YearMonth DEC = YearMonth.of(2026, 12);

    @Autowired UsageService usage;
    @Autowired DrawService draws;
    @Autowired AccessService accessService;
    @Autowired StockService stock;
    @Autowired StockItemRepository items;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        clear();
        clock.set(Instant.parse("2026-12-20T10:00:00Z"));
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ACTIVE', 0), ('c2', 'Green Farm', 'ACTIVE', 0)");
        for (String feedType : List.of("Grower", "Starter")) {
            as(OPERATOR, () -> stock.receive(feedType, kg(1000), "po-1"));
            String itemId = as(OPERATOR, () -> items.findByFeedKey(feedType.toLowerCase()).orElseThrow().getId());
            as(OPERATOR, () -> stock.updateSettings(itemId, new BigDecimal("2.50"), null));
        }
    }

    @AfterEach
    void tearDown() {
        CallerContext.clear();
        clear();
    }

    private void clear() {
        for (String table : List.of("feed_issues", "reservations", "idempotency_keys", "company_prices",
                "stock_movements", "stock_items", "feed_access", "companies")) {
            jdbc.update("delete from warehouse." + table);
        }
    }

    @Test
    void feedIsCountedInTheMonthItWasFedNotTheMonthItWasDrawn() {
        Access access = access(C1, "batch-1");
        draw(access, "Grower", new Line(NOVEMBER, kg(10)), new Line(DECEMBER, kg(20)), new Line(TODAY, kg(5)));

        assertThat(all(NOV, DEC, null))
                .extracting(UsageRow::companyId, UsageRow::companyName, UsageRow::batchId, UsageRow::batchName,
                        UsageRow::month, UsageRow::feedType, row -> row.netKg().intValueExact())
                .containsExactly(
                        tuple("c1", "Blue Farm", "batch-1", "Batch batch-1", NOV, "Grower", 10),
                        tuple("c1", "Blue Farm", "batch-1", "Batch batch-1", DEC, "Grower", 25));
    }

    @Test
    void returnedFeedIsNotCountedAndAFullyReturnedFeedHasNoRow() {
        Access access = access(C1, "batch-1");
        String grower = draw(access, "Grower", new Line(TODAY, kg(30))).issues().get(0).issueId();
        String starter = draw(access, "Starter", new Line(TODAY, kg(8))).issues().get(0).issueId();
        as(C1, () -> draws.returnFeed(grower, kg(12.5)));
        as(C1, () -> draws.returnFeed(starter, kg(8)));

        assertThat(all(DEC, DEC, null))
                .extracting(UsageRow::feedType, row -> row.netKg().toPlainString())
                .containsExactly(tuple("Grower", "17.500"));
    }

    @Test
    void replacedFeedIsCountedOnce() {
        Access access = access(C1, "batch-1");
        String first = draw(access, "Grower", new Line(TODAY, kg(30))).issues().get(0).issueId();
        as(C1, () -> draws.draw(new DrawRequest(access.id(), "Starter", List.of(new Line(TODAY, kg(10))),
                List.of(first)), access.token()));

        assertThat(all(DEC, DEC, null))
                .extracting(UsageRow::feedType, row -> row.netKg().intValueExact())
                .containsExactly(tuple("Starter", 10));
    }

    @Test
    void onlyTheMonthsAndFeedTypeAskedForAreCounted() {
        Access access = access(C1, "batch-1");
        draw(access, "Grower", new Line(NOVEMBER, kg(10)), new Line(DECEMBER, kg(20)));
        draw(access, "Starter", new Line(DECEMBER, kg(3)));

        assertThat(all(DEC, DEC, null)).extracting(UsageRow::feedType).containsExactly("Grower", "Starter");
        assertThat(all(NOV, NOV, null)).extracting(UsageRow::month).containsExactly(NOV);
        assertThat(all(NOV, DEC, " STARTER ")).extracting(row -> row.netKg().intValueExact()).containsExactly(3);
        assertThat(all(NOV, DEC, "  ")).hasSize(3);
    }

    @Test
    void aCompanySeesOnlyItsOwnUsageWhicheverOfItsAccountsAsks() {
        draw(access(C1, "batch-1"), "Grower", new Line(TODAY, kg(10)));
        draw(access(C2, "batch-9"), "Grower", new Line(TODAY, kg(99)));

        assertThat(as(C1, () -> usage.forMyCompany(DEC, DEC, null)))
                .extracting(UsageRow::companyId, row -> row.netKg().intValueExact())
                .containsExactly(tuple("c1", 10));
        assertThat(as(C1_BRANCH, () -> usage.forMyCompany(DEC, DEC, "grower")))
                .extracting(UsageRow::companyId).containsExactly("c1");
        assertThat(as(C2, () -> usage.forMyCompany(DEC, DEC, null)))
                .extracting(UsageRow::companyName, row -> row.netKg().intValueExact())
                .containsExactly(tuple("Green Farm", 99));
        assertThat(all(DEC, DEC, null)).extracting(UsageRow::companyName)
                .containsExactly("Blue Farm", "Green Farm");
    }

    @Test
    void onlyTheOperatorReadsEveryCompany() {
        assertThatThrownBy(() -> as(C1, () -> usage.forAllCompanies(DEC, DEC, null)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void theDefaultIsTheTwelveMonthsUpToThisMonthInTheWarehouseZone() {
        jdbc.update("insert into warehouse.feed_access (id, tenant_id, account_id, batch_id, batch_name, pond_names, "
                + "requested_feed_types, expected_kg_per_day, requested_from, requested_to, feed_types, status, "
                + "created_at, version) values ('a', 'c1', 'c1', 'batch-1', 'Batch 1', '{}', '{}', 1, "
                + "date '2026-01-01', date '2027-12-31', '{}', 'PENDING', now(), 0)");
        jdbc.update("insert into warehouse.feed_issues (id, tenant_id, account_id, access_id, batch_id, batch_name, "
                + "pond_names, stock_item_id, feed_type, feeding_date, kg, from_reserved_kg, returned_kg, "
                + "price_per_kg, draw_id, created_at, version) "
                + "select d::text, 'c1', 'c1', 'a', 'batch-1', 'Batch 1', '{}', s.id, 'Grower', d, 1, 0, 0, 1, 'd', "
                + "now(), 0 from warehouse.stock_items s, unnest(array[date '2026-01-31', date '2026-02-01', date '2027-01-01', "
                + "date '2027-02-01']) d where s.feed_key = 'grower'");
        // 00:30 on 1 January in Johannesburg, which is still December in UTC
        clock.set(Instant.parse("2026-12-31T22:30:00Z"));

        assertThat(all(null, null, null)).extracting(UsageRow::month)
                .containsExactly(YearMonth.of(2026, 2), YearMonth.of(2027, 1));
        assertThat(as(C1, () -> usage.forMyCompany(null, null, null))).hasSize(2);
        assertThat(all(null, YearMonth.of(2026, 2), null)).extracting(UsageRow::month)
                .containsExactly(YearMonth.of(2026, 1), YearMonth.of(2026, 2));
        assertThat(all(YearMonth.of(2027, 1), null, null)).extracting(UsageRow::month)
                .containsExactly(YearMonth.of(2027, 1));
    }

    @Test
    void aRangeMustRunForwardsAndCoverAtMostThirtySixMonths() {
        assertThatThrownBy(() -> all(DEC, NOV, null)).isInstanceOf(BusinessException.class);
        assertThat(all(YearMonth.of(2024, 1), DEC, null)).isEmpty();
        assertThatThrownBy(() -> all(YearMonth.of(2023, 12), DEC, null)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("36");
        assertThatThrownBy(() -> all(YearMonth.of(999_999_999, 1), YearMonth.of(999_999_999, 2), null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(C1, () -> usage.forMyCompany(DEC, NOV, null)))
                .isInstanceOf(BusinessException.class);
    }

    private record Access(Caller caller, String id, String token) {
    }

    private Access access(Caller caller, String batchId) {
        LocalDate from = LocalDate.of(2026, 11, 1);
        LocalDate to = LocalDate.of(2026, 12, 31);
        FeedAccess pending = as(caller, () -> accessService.request(new AccessRequest(batchId, "Batch " + batchId,
                List.of("Pond A"), List.of("Grower", "Starter"), kg(120), from, to)));
        as(OPERATOR, () -> accessService.approve(pending.getId(),
                new AccessApproval(List.of("Grower", "Starter"), kg(120), from, to)));
        return new Access(caller, pending.getId(), as(caller, () -> accessService.collectToken(pending.getId())));
    }

    private DrawResult draw(Access access, String feedType, Line... lines) {
        return as(access.caller(), () -> draws.draw(
                new DrawRequest(access.id(), feedType, List.of(lines), List.of()), access.token()));
    }

    private List<UsageRow> all(YearMonth from, YearMonth to, String feedType) {
        return as(OPERATOR, () -> usage.forAllCompanies(from, to, feedType));
    }

    private static BigDecimal kg(double kg) {
        return BigDecimal.valueOf(kg);
    }

    private static <T> T as(Caller caller, Supplier<T> work) {
        Caller before = CallerContext.get();
        CallerContext.set(caller);
        try {
            return caller.operator() ? OperatorScope.call(work) : work.get();
        } finally {
            CallerContext.set(before);
        }
    }
}
