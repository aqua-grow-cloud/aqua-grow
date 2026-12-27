package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.AccessApproval;
import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.dto.DrawRequest;
import com.aquagrow.warehouse.dto.DrawRequest.Line;
import com.aquagrow.warehouse.dto.DrawResult;
import com.aquagrow.warehouse.dto.ReturnResult;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.idempotency.IdempotencyConflictException;
import com.aquagrow.warehouse.idempotency.IdempotencyService;
import com.aquagrow.warehouse.idempotency.IdempotentRequest;
import com.aquagrow.warehouse.model.FeedAccess;
import com.aquagrow.warehouse.model.StockItem;
import com.aquagrow.warehouse.repository.StockItemRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.security.TenantIsolationException;
import com.aquagrow.warehouse.support.PostgresTest;
import com.aquagrow.warehouse.support.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import({DrawService.class, ReservationService.class, AccessService.class, LateEntry.class,
        CompanyService.class, StockService.class, IdempotencyService.class, TestClock.Config.class})
class DrawServiceTest {

    private static final Caller OPERATOR = new Caller("operator", "operator", "Warehouse", true, false);
    private static final Caller SYSTEM = new Caller(null, null, null, false, true);
    private static final Caller C1 = new Caller("c1", "c1", "Blue Farm", false, false);
    private static final Caller C1_BRANCH = new Caller("c1-north", "c1", "Blue Farm", false, false);
    private static final Caller C2 = new Caller("c2", "c2", "Green Farm", false, false);

    /** 00:30 on 20 December in Johannesburg, which is still the 19th in UTC. */
    private static final Instant HALF_PAST_MIDNIGHT = Instant.parse("2026-12-19T22:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);

    @Autowired DrawService draws;
    @Autowired ReservationService reservations;
    @Autowired AccessService accessService;
    @Autowired StockService stock;
    @Autowired IdempotencyService idempotency;
    @Autowired StockItemRepository items;
    @Autowired TestClock clock;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    /** Each company's access to Grower and Starter, and its token. */
    private FeedAccess access1;
    private FeedAccess access2;
    private String token1;
    private String token2;

    @BeforeEach
    void setUp() {
        clear();
        clock.set(HALF_PAST_MIDNIGHT);
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ACTIVE', 0), ('c2', 'Green Farm', 'ACTIVE', 0)");
        receive("Grower", 100);
        price("Grower", "2.50");
        as(OPERATOR, () -> reservations.setReservation("c1", "Grower", kg(60)));
        access1 = approvedAccess(C1, "batch-1", TODAY.minusDays(10), TODAY.plusDays(10));
        token1 = as(C1, () -> accessService.collectToken(access1.getId()));
        access2 = approvedAccess(C2, "batch-9", TODAY.minusDays(10), TODAY.plusDays(10));
        token2 = as(C2, () -> accessService.collectToken(access2.getId()));
    }

    @AfterEach
    void tearDown() {
        CallerContext.clear();
        clear();
    }

    private void clear() {
        for (String table : List.of("feed_issues", "reservations", "idempotency_keys", "company_prices",
                "stock_movements", "stock_items", "feed_access_changes", "feed_access", "companies")) {
            jdbc.update("delete from warehouse." + table);
        }
    }

    // --- The plan's scenario: stock 100 kg, c1 reserves 60 ---

    @Test
    void aReservationIsTakenFirstAndRefilledLast() {
        assertThat(available("c1")).isEqualByComparingTo(kg(100));
        assertThat(available("c2")).isEqualByComparingTo(kg(40));
        assertThatThrownBy(() -> drawAs(C2, kg(41))).hasMessageContaining("Not enough");
        assertThatThrownBy(() -> as(OPERATOR, () -> reservations.setReservation("c2", "Grower", kg(41))))
                .isInstanceOf(BusinessException.class);

        DrawResult r = drawAs(C1, kg(80));                  // 60 reserved + 20 shared
        assertThat(reservation("c1")).isEqualByComparingTo(kg(0));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(20));
        assertThat(available("c2")).isEqualByComparingTo(kg(20));

        returnKg(C1, r.issues().get(0).issueId(), kg(30));  // 20 to shared, 10 to the reservation
        assertThat(reservation("c1")).isEqualByComparingTo(kg(10));
        assertThat(available("c2")).isEqualByComparingTo(kg(40));
        assertThatThrownBy(() -> returnKg(C1, r.issues().get(0).issueId(), kg(51)))
                .isInstanceOf(BusinessException.class);

        returnKg(C1, r.issues().get(0).issueId(), kg(50));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(60));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
    }

    @Test
    void anIssueRecordsWhoDrewWhatAndAtWhichPrice() {
        DrawResult r = drawAs(C1, kg(12.5));

        DrawResult.Issued issued = r.issues().get(0);
        assertThat(issued.feedingDate()).isEqualTo(TODAY);
        assertThat(issued.kg()).isEqualByComparingTo("12.5");
        assertThat(issued.pricePerKg()).isEqualByComparingTo("2.50");
        Map<String, Object> row = jdbc.queryForMap("select * from warehouse.feed_issues where id = ?",
                issued.issueId());
        assertThat(row).containsEntry("tenant_id", "c1").containsEntry("account_id", "c1")
                .containsEntry("access_id", access1.getId()).containsEntry("batch_id", "batch-1")
                .containsEntry("feed_type", "Grower");
        assertThat(jdbc.queryForObject("select type from warehouse.stock_movements where reference = ?",
                String.class, issued.issueId())).isEqualTo("ISSUE");
    }

    @Test
    void aCompanyPriceIsUsedInsteadOfTheSellingPrice() {
        String itemId = item("Grower").getId();
        as(OPERATOR, () -> stock.setCompanyPrice("c1", itemId, new BigDecimal("2.10")));

        assertThat(drawAs(C1, kg(1)).issues().get(0).pricePerKg()).isEqualByComparingTo("2.10");
        assertThat(drawAs(C2, kg(1)).issues().get(0).pricePerKg()).isEqualByComparingTo("2.50");
    }

    // --- The daily maximum ---

    @Test
    void twoDrawsThatTogetherExceedTheDailyMaximumIssueOnceWhenOneWaitsForTheOther() {
        receive("Grower", 200);

        assertThatThrownBy(() -> whileUncommitted(C1, () -> drawAs(C1, kg(80)), C1, () -> drawAs(C1, kg(80))))
                .hasCauseInstanceOf(BusinessException.class)
                .hasMessageContaining("daily maximum");

        assertThat(issueCount()).isOne();
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(220));
    }

    @Test
    void twoConcurrentDrawsOverTheDailyMaximumIssueOnce() throws Exception {
        receive("Grower", 200);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<CompletableFuture<Boolean>> tries = List.of(1, 2).stream()
                    .map(i -> CompletableFuture.supplyAsync(() -> {
                        await(start);
                        try {
                            drawAs(C1, kg(80));
                            return true;
                        } catch (BusinessException refused) {
                            return false;
                        }
                    }, threads))
                    .toList();
            start.countDown();
            assertThat(tries.stream().map(CompletableFuture::join)).containsExactlyInAnyOrder(true, false);
        }
        assertThat(issueCount()).isOne();
    }

    @Test
    void theDailyMaximumCountsFeedReturnedAsNotDrawn() {
        receive("Grower", 100);
        DrawResult r = drawAs(C1, kg(100));
        returnKg(C1, r.issues().get(0).issueId(), kg(30));

        drawAs(C1, kg(50));

        assertThatThrownBy(() -> drawAs(C1, kg(0.001))).hasMessageContaining("daily maximum");
        // Another feeding date has its own maximum
        assertThat(draw(C1, request(access1, "Grower", line(TODAY.minusDays(1), 20))).issues()).hasSize(1);
    }

    @Test
    void replacingA100KgIssueWith110KgUnderAMaximumOf120Succeeds() {
        receive("Grower", 50);
        DrawResult first = drawAs(C1, kg(100));
        String replaced = first.issues().get(0).issueId();
        assertThatThrownBy(() -> drawAs(C1, kg(110))).hasMessageContaining("daily maximum");

        DrawResult second = draw(C1, new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 110)),
                List.of(replaced)));

        assertThat(second.issues()).hasSize(1);
        assertThat(netKg(access1, TODAY)).isEqualByComparingTo(kg(110));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(40));
        assertThat(jdbc.queryForObject("select returned_kg from warehouse.feed_issues where id = ?",
                BigDecimal.class, replaced)).isEqualByComparingTo(kg(100));
        // An issue is replaced once
        assertThatThrownBy(() -> draw(C1, new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 1)),
                List.of(replaced)))).isInstanceOf(BusinessException.class);
    }

    @Test
    void aReplacementMayChangeTheFeedTypeAndDate() {
        receive("Starter", 50);
        price("Starter", "3.00");
        DrawResult first = drawAs(C1, kg(80));

        draw(C1, new DrawRequest(access1.getId(), "Starter", List.of(line(TODAY.minusDays(1), 40)),
                List.of(first.issues().get(0).issueId())));

        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(60));
        assertThat(onHand("Starter")).isEqualByComparingTo(kg(10));
        assertThat(netKg(access1, TODAY)).isEqualByComparingTo(kg(0));
    }

    @Test
    void onlyIssuesOfTheSameAccessCanBeReplaced() {
        DrawResult other = drawAs(C2, kg(10));
        FeedAccess second = approvedAccess(C1, "batch-2", TODAY.minusDays(1), TODAY.plusDays(1));
        String secondToken = as(C1, () -> accessService.collectToken(second.getId()));
        DrawResult own = drawAs(C1, kg(10));

        assertThatThrownBy(() -> draw(C1, new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 1)),
                List.of(other.issues().get(0).issueId())))).isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> as(C1, () -> draws.draw(new DrawRequest(second.getId(), "Grower",
                List.of(line(TODAY, 1)), List.of(own.issues().get(0).issueId())), secondToken)))
                .isInstanceOf(BusinessException.class);
        assertThat(issueCount()).isEqualTo(2);
    }

    // --- All or nothing, and in the order asked ---

    @Test
    void aBulkDrawWithOneBadLineIssuesNothing() {
        assertThatThrownBy(() -> draw(C1, request(access1, "Grower", line(TODAY, 20), line(TODAY.plusDays(1), 20))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> draw(C1, request(access1, "Grower", line(TODAY.minusDays(1), 50),
                line(TODAY, 10), line(TODAY.minusDays(1), 80)))).hasMessageContaining("daily maximum");
        assertThatThrownBy(() -> draw(C1, request(access1, "Grower", line(TODAY, 20), line(TODAY.minusDays(1), 0))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> draw(C1, request(access1, "Grower", line(TODAY, 90), line(TODAY.minusDays(1), 20))))
                .hasMessageContaining("Not enough");

        assertThat(issueCount()).isZero();
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(60));
    }

    @Test
    void theIssuesComeInTheOrderOfTheLines() {
        DrawResult r = draw(C1, request(access1, "Grower", line(TODAY.minusDays(2), 10), line(TODAY, 20),
                line(TODAY.minusDays(1), 30), line(TODAY, 5)));

        assertThat(r.issues()).extracting(DrawResult.Issued::feedingDate)
                .containsExactly(TODAY.minusDays(2), TODAY, TODAY.minusDays(1), TODAY);
        assertThat(r.issues()).extracting(i -> i.kg().intValue()).containsExactly(10, 20, 30, 5);
    }

    // --- What may be drawn ---

    @Test
    void feedOutsideTheApprovalIsRefused() {
        receive("Finisher", 50);
        price("Finisher", "4.00");

        assertThatThrownBy(() -> draw(C1, request(access1, "Finisher", line(TODAY, 1))))
                .hasMessageContaining("not approved");
        assertThatThrownBy(() -> draw(C1, request(access1, "Grower", line(TODAY.minusDays(11), 1))))
                .hasMessageContaining("outside");
        assertThat(issueCount()).isZero();
        // The feed type is compared as stock compares it
        assertThat(draw(C1, request(access1, " grower ", line(TODAY, 1))).issues()).hasSize(1);
    }

    @Test
    void todayIsTheWarehousesDateNotUtcs() {
        // 00:30 on the 20th locally: the 20th may be fed, the 21st not yet
        assertThat(draw(C1, request(access1, "Grower", line(TODAY, 1))).issues()).hasSize(1);
        assertThatThrownBy(() -> draw(C1, request(access1, "Grower", line(TODAY.plusDays(1), 1))))
                .hasMessageContaining("future");

        clock.set(Instant.parse("2026-12-20T21:59:00Z")); // 23:59 on the 20th locally
        assertThatThrownBy(() -> draw(C1, request(access1, "Grower", line(TODAY.plusDays(1), 1))))
                .hasMessageContaining("future");
        clock.set(Instant.parse("2026-12-20T22:00:00Z")); // midnight
        assertThat(draw(C1, request(access1, "Grower", line(TODAY.plusDays(1), 1))).issues()).hasSize(1);
    }

    @Test
    void anAccessApprovedFromTomorrowCannotDrawToday() {
        FeedAccess later = approvedAccess(C1, "batch-2", TODAY.plusDays(1), TODAY.plusDays(5));
        String token = as(C1, () -> accessService.collectToken(later.getId()));

        assertThatThrownBy(() -> as(C1, () -> draws.draw(request(later, "Grower", line(TODAY, 1)), token)))
                .hasMessageContaining("outside");
    }

    @Test
    void aFeedTypeWithoutAPriceIsRefused() {
        receive("Starter", 50);

        assertThatThrownBy(() -> draw(C1, request(access1, "Starter", line(TODAY, 1))))
                .hasMessageContaining("price");

        price("Starter", "3.00");
        assertThat(draw(C1, request(access1, "Starter", line(TODAY, 1))).issues()).hasSize(1);
    }

    @Test
    void aDrawNeedsTheTokenOfAnApprovedAccessOfTheCallersAccount() {
        assertThatThrownBy(() -> as(C1, () -> draws.draw(request(access1, "Grower", line(TODAY, 1)), "guess")))
                .hasMessageContaining("not valid");
        assertThatThrownBy(() -> as(C1, () -> draws.draw(request(access1, "Grower", line(TODAY, 1)), null)))
                .hasMessageContaining("not valid");
        assertThatThrownBy(() -> as(C1_BRANCH, () -> draws.draw(request(access1, "Grower", line(TODAY, 1)),
                token1))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(C2, () -> draws.draw(request(access1, "Grower", line(TODAY, 1)), token1)))
                .isInstanceOf(TenantIsolationException.class);

        as(OPERATOR, () -> accessService.revoke(access1.getId()));
        assertThatThrownBy(() -> drawAs(C1, kg(1))).hasMessageContaining("revoked");
        assertThat(issueCount()).isZero();
    }

    @Test
    void aSuspendedCompanyCannotDraw() {
        jdbc.update("update warehouse.companies set status = 'SUSPENDED' where tenant_id = 'c1'");

        assertThatThrownBy(() -> drawAs(C1, kg(1))).hasMessageContaining("suspended");
    }

    @Test
    void anInvalidDrawIsRefused() {
        for (DrawRequest bad : List.of(
                new DrawRequest(null, "Grower", List.of(line(TODAY, 1)), null),
                new DrawRequest(access1.getId(), " ", List.of(line(TODAY, 1)), null),
                new DrawRequest(access1.getId(), "Grower", List.of(), null),
                new DrawRequest(access1.getId(), "Grower", null, null),
                new DrawRequest(access1.getId(), "Grower", List.of(new Line(null, kg(1))), null),
                new DrawRequest(access1.getId(), "Grower", List.of(new Line(TODAY, null)), null),
                new DrawRequest(access1.getId(), "Grower", List.of(new Line(TODAY, kg(-1))), null),
                new DrawRequest(access1.getId(), "Grower", List.of(new Line(TODAY, new BigDecimal("0.0001"))),
                        null),
                new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 1)), List.of(" ")),
                new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 1)), List.of("no-such-issue")))) {
            assertThatThrownBy(() -> draw(C1, bad)).as(bad.toString()).isInstanceOf(BusinessException.class);
        }
        assertThat(issueCount()).isZero();
    }

    // --- Companies drawing the same stock ---

    @Test
    void twoCompaniesCannotBothTakeTheLastSharedStock() {
        // c1 needs 30 of the 40 shared kg; c2 then asks for 30 and finds 10
        assertThatThrownBy(() -> whileUncommitted(C1, () -> drawAs(C1, kg(90)), C2, () -> drawAs(C2, kg(30))))
                .hasCauseInstanceOf(BusinessException.class)
                .hasMessageContaining("Not enough");

        assertThat(issueCount()).isOne();
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(10));
        assertThat(available("c2")).isEqualByComparingTo(kg(10));
    }

    @Test
    void theRefusalTellsACompanyOnlyWhatItMayDraw() {
        assertThatThrownBy(() -> drawAs(C2, kg(41)))
                .hasMessageContaining("40 kg")
                .hasMessageNotContaining("100")
                .hasMessageNotContaining("60");
    }

    // --- Returns ---

    @Test
    void onlyTheAccountThatDrewMayReturnAndWithoutAToken() {
        String issueId = drawAs(C1, kg(10)).issues().get(0).issueId();

        assertThatThrownBy(() -> returnKg(C1_BRANCH, issueId, kg(1))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> returnKg(C2, issueId, kg(1))).isInstanceOf(TenantIsolationException.class);

        // Revoked, closed or suspended: feed can still be given back
        as(OPERATOR, () -> accessService.revoke(access1.getId()));
        jdbc.update("update warehouse.companies set status = 'SUSPENDED' where tenant_id = 'c1'");
        ReturnResult result = returnKg(C1, issueId, kg(4));

        assertThat(result.kg()).isEqualByComparingTo(kg(4));
        assertThat(result.remainingKg()).isEqualByComparingTo(kg(6));
        assertThat(jdbc.queryForObject("select count(*) from warehouse.stock_movements where type = 'RETURN' "
                + "and reference = ?", Integer.class, issueId)).isOne();
    }

    @Test
    void anInvalidReturnIsRefused() {
        String issueId = drawAs(C1, kg(10)).issues().get(0).issueId();

        assertThatThrownBy(() -> returnKg(C1, issueId, kg(0))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> returnKg(C1, issueId, null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> returnKg(C1, issueId, new BigDecimal("0.0001")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> returnKg(C1, "no-such-issue", kg(1))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> returnKg(C1, issueId, kg(10.001))).isInstanceOf(BusinessException.class);
    }

    @Test
    void theSystemReturnsFeedOnceForAKeyAndOnlyForTheIssuesCompany() {
        String issueId = drawAs(C1, kg(10)).issues().get(0).issueId();

        ReturnResult once = systemReturn("c1", "r-1", issueId, kg(4));
        ReturnResult again = systemReturn("c1", "r-1", issueId, kg(4));

        assertThat(again).isEqualTo(once);
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(94));
        assertThatThrownBy(() -> systemReturn("c2", "r-2", issueId, kg(1))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(C1, () -> draws.returnAsSystem("c1", issueId, kg(1))))
                .isInstanceOf(AccessDeniedException.class);
    }

    // --- Cancelling a draw by its key ---

    @Test
    void aDrawAfterItsKeyWasCancelledIsRefused() {
        DrawResult nothing = cancel("c1", "k-late");

        assertThat(nothing.issues()).isEmpty();
        assertThatThrownBy(() -> keyedDraw(C1, "k-late", request(access1, "Grower", line(TODAY, 10))))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(issueCount()).isZero();
    }

    @Test
    void cancellingADrawGivesItsFeedBackOnceEvenWhenRevoked() {
        DrawResult drawn = keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 50), line(TODAY, 30)));
        as(OPERATOR, () -> accessService.revoke(access1.getId()));

        DrawResult cancelled = cancel("c1", "k-1");

        assertThat(cancelled).isEqualTo(drawn);
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(60));
        assertThat(netKg(access1, TODAY)).isEqualByComparingTo(kg(0));

        assertThat(cancel("c1", "k-1")).isEqualTo(drawn);
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
        assertThat(jdbc.queryForObject("select count(*) from warehouse.stock_movements where type = 'RETURN'",
                Integer.class)).isEqualTo(2);
        assertThatThrownBy(() -> keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 50), line(TODAY, 30))))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void cancellingADrawReturnsOnlyWhatIsLeftOfItsIssues() {
        DrawResult drawn = keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 80)));
        returnKg(C1, drawn.issues().get(0).issueId(), kg(30));

        cancel("c1", "k-1");

        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(60));
    }

    @Test
    void cancellingAReplacingDrawRestoresTheIssuesItReplaced() {
        DrawResult first = keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 80))); // 60 reserved + 20
        String replaced = first.issues().get(0).issueId();
        keyedDraw(C1, "k-2", new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 90)), List.of(replaced)));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(10));

        cancel("c1", "k-2");

        // As after the first draw alone
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(20));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(0));
        assertThat(netKg(access1, TODAY)).isEqualByComparingTo(kg(80));
        Map<String, Object> row = jdbc.queryForMap("select returned_kg, replaced_by_draw_id, replaced_kg "
                + "from warehouse.feed_issues where id = ?", replaced);
        assertThat((BigDecimal) row.get("returned_kg")).isEqualByComparingTo(kg(0));
        assertThat(row.get("replaced_by_draw_id")).isNull();
        assertThat(row.get("replaced_kg")).isNull();
        // The restored issue returns as it was drawn: shared first, reserved last
        returnKg(C1, replaced, kg(80));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(60));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
    }

    @Test
    void aCancelThatCannotRestoreTheReplacedFeedFailsAndLeavesTheKeyUsable() {
        receive("Starter", 50);
        price("Starter", "3.00");
        DrawResult first = keyedDraw(C1, "k-1", request(access1, "Starter", line(TODAY, 50)));
        DrawRequest replacing = new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 50)),
                List.of(first.issues().get(0).issueId()));
        DrawResult second = keyedDraw(C1, "k-2", replacing);
        draw(C2, request(access2, "Starter", line(TODAY, 50)));

        assertThatThrownBy(() -> cancel("c1", "k-2")).hasMessageContaining("Not enough");

        assertThat(jdbc.queryForObject("select burned from warehouse.idempotency_keys where idem_key = 'k-2'",
                Boolean.class)).isFalse();
        assertThat(keyedDraw(C1, "k-2", replacing)).isEqualTo(second);
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(50));
        assertThat(onHand("Starter")).isEqualByComparingTo(kg(0));
    }

    @Test
    void aCancelTakesFromUnreservedStockWhatALoweredReservationNoLongerHolds() {
        receive("Starter", 50);
        price("Starter", "3.00");
        DrawResult first = keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 80))); // 60 reserved + 20
        String replaced = first.issues().get(0).issueId();
        keyedDraw(C1, "k-2", new DrawRequest(access1.getId(), "Starter", List.of(line(TODAY, 40)), List.of(replaced)));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(60));
        as(OPERATOR, () -> reservations.setReservation("c1", "Grower", kg(30)));

        cancel("c1", "k-2");

        // 30 from what is left of the reservation, 50 from unreserved stock
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(20));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(0));
        assertThat(onHand("Starter")).isEqualByComparingTo(kg(50));
        assertThat(jdbc.queryForObject("select from_reserved_kg from warehouse.feed_issues where id = ?",
                BigDecimal.class, replaced)).isEqualByComparingTo(kg(30));
        // A later return refills the reservation only with what came from it
        returnKg(C1, replaced, kg(80));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(30));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
    }

    @Test
    void aRestoredIssueThatWasPartlyReturnedRefillsOnlyWhatTheRestoreTookFromTheReservation() {
        receive("Starter", 50);
        price("Starter", "3.00");
        DrawResult first = keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 80))); // 60 reserved + 20
        String replaced = first.issues().get(0).issueId();
        returnKg(C1, replaced, kg(30));                    // 20 to shared, 10 to the reservation
        keyedDraw(C1, "k-2", new DrawRequest(access1.getId(), "Starter", List.of(line(TODAY, 10)), List.of(replaced)));
        as(OPERATOR, () -> reservations.setReservation("c1", "Grower", kg(0)));

        cancel("c1", "k-2");                              // all 50 from unreserved stock

        assertThat(reservation("c1")).isEqualByComparingTo(kg(0));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(50));
        returnKg(C1, replaced, kg(50));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(0));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(100));
    }

    @Test
    void aCancelTakesFromTheReservationWhatUnreservedStockCannotCover() {
        DrawResult first = keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 80))); // 60 reserved + 20
        String replaced = first.issues().get(0).issueId();
        receive("Starter", 50);
        price("Starter", "3.00");
        keyedDraw(C1, "k-2", new DrawRequest(access1.getId(), "Starter", List.of(line(TODAY, 10)), List.of(replaced)));
        // The operator now holds 90 for c1 and corrects stock down to 90: nothing is unreserved
        as(OPERATOR, () -> reservations.setReservation("c1", "Grower", kg(90)));
        as(OPERATOR, () -> stock.adjust("Grower", kg(-10), "count"));

        cancel("c1", "k-2");

        // All 80 from the reservation, which the issue now records
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(10));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(10));
        assertThat(jdbc.queryForObject("select from_reserved_kg from warehouse.feed_issues where id = ?",
                BigDecimal.class, replaced)).isEqualByComparingTo(kg(80));
        returnKg(C1, replaced, kg(80));
        assertThat(reservation("c1")).isEqualByComparingTo(kg(90));
    }

    @Test
    void aCancelIsRefusedWhenALaterDrawReplacedItsIssues() {
        receive("Grower", 200);
        DrawResult first = keyedDraw(C1, "k-1", request(access1, "Grower", line(TODAY, 80)));
        DrawResult second = keyedDraw(C1, "k-2", new DrawRequest(access1.getId(), "Grower",
                List.of(line(TODAY, 90)), List.of(first.issues().get(0).issueId())));
        keyedDraw(C1, "k-3", new DrawRequest(access1.getId(), "Grower", List.of(line(TODAY, 100)),
                List.of(second.issues().get(0).issueId())));

        assertThatThrownBy(() -> cancel("c1", "k-2")).hasMessageContaining("since been replaced by another draw");

        assertThat(jdbc.queryForObject("select burned from warehouse.idempotency_keys where idem_key = 'k-2'",
                Boolean.class)).isFalse();
        assertThat(netKg(access1, TODAY)).isEqualByComparingTo(kg(100));
        assertThat(onHand("Grower")).isEqualByComparingTo(kg(200));
    }

    @Test
    void onlyTheSystemCancelsAndOnlyDrawKeys() {
        keyedReturnAs(C1, "r-1", drawAs(C1, kg(10)).issues().get(0).issueId(), kg(1));

        assertThatThrownBy(() -> as(C1, () -> draws.cancel("c1", "k-1"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> cancel("c1", "r-1")).isInstanceOf(IdempotencyConflictException.class);
    }

    // --- Helpers ---

    private static BigDecimal kg(double value) {
        return BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.UNNECESSARY);
    }

    // --- Late entry ---

    @Test
    void feedingWithinTheDatesCanBeEnteredForThreeDaysAfterTheEnd() {
        FeedAccess ended = approvedAccess(C1, "batch-late", TODAY.minusDays(10), TODAY);
        String token = as(C1, () -> accessService.collectToken(ended.getId()));

        clock.set(HALF_PAST_MIDNIGHT.plus(3, ChronoUnit.DAYS));
        assertThat(drawOn(ended, token, TODAY).issues()).hasSize(1);
        assertThatThrownBy(() -> drawOn(ended, token, TODAY.plusDays(1)))
                .hasMessageContaining("outside this access");

        clock.set(HALF_PAST_MIDNIGHT.plus(4, ChronoUnit.DAYS));
        assertThatThrownBy(() -> drawOn(ended, token, TODAY)).hasMessageContaining("expired");
    }

    @Test
    void aRevokedAccessTakesNoLateEntry() {
        FeedAccess ended = approvedAccess(C1, "batch-late", TODAY.minusDays(10), TODAY);
        String token = as(C1, () -> accessService.collectToken(ended.getId()));
        clock.set(HALF_PAST_MIDNIGHT.plus(1, ChronoUnit.DAYS));

        as(OPERATOR, () -> accessService.revoke(ended.getId()));

        assertThatThrownBy(() -> drawOn(ended, token, TODAY)).hasMessageContaining("revoked");
    }

    private DrawResult drawOn(FeedAccess access, String token, LocalDate date) {
        return as(C1, () -> draws.draw(request(access, "Grower", line(date, 10)), token));
    }

    private static Line line(LocalDate date, double kg) {
        return new Line(date, kg(kg));
    }

    private static DrawRequest request(FeedAccess access, String feedType, Line... lines) {
        return new DrawRequest(access.getId(), feedType, List.of(lines), List.of());
    }

    private FeedAccess accessOf(Caller caller) {
        return caller.companyId().equals("c1") ? access1 : access2;
    }

    private String tokenOf(Caller caller) {
        return caller.companyId().equals("c1") ? token1 : token2;
    }

    private DrawResult draw(Caller caller, DrawRequest request) {
        return as(caller, () -> draws.draw(request, tokenOf(caller)));
    }

    private DrawResult drawAs(Caller caller, BigDecimal kg) {
        return draw(caller, new DrawRequest(accessOf(caller).getId(), "Grower", List.of(new Line(TODAY, kg)),
                List.of()));
    }

    /** As {@code DrawController} does it. */
    private DrawResult keyedDraw(Caller caller, String key, DrawRequest request) {
        return as(caller, () -> idempotency.execute(caller.companyId(), key,
                IdempotentRequest.of(DrawService.DRAW, request, caller.accountId()), DrawResult.class,
                () -> draws.draw(request, tokenOf(caller))));
    }

    private ReturnResult returnKg(Caller caller, String issueId, BigDecimal kg) {
        return as(caller, () -> draws.returnFeed(issueId, kg));
    }

    private ReturnResult keyedReturnAs(Caller caller, String key, String issueId, BigDecimal kg) {
        return as(caller, () -> idempotency.execute(caller.companyId(), key,
                DrawService.returnRequest(issueId, kg), ReturnResult.class,
                () -> draws.returnFeed(issueId, kg)));
    }

    /** As {@code SystemController} does it. */
    private ReturnResult systemReturn(String companyId, String key, String issueId, BigDecimal kg) {
        return as(SYSTEM, () -> idempotency.execute(companyId, key,
                DrawService.returnRequest(issueId, kg), ReturnResult.class,
                () -> draws.returnAsSystem(companyId, issueId, kg)));
    }

    private DrawResult cancel(String companyId, String key) {
        return as(SYSTEM, () -> draws.cancel(companyId, key));
    }

    private FeedAccess approvedAccess(Caller caller, String batchId, LocalDate from, LocalDate to) {
        FeedAccess pending = as(caller, () -> accessService.request(new AccessRequest(batchId, "Batch " + batchId,
                List.of("Pond A"), List.of("Grower", "Starter", "Finisher"), kg(120), from, to)));
        return as(OPERATOR, () -> accessService.approve(pending.getId(),
                new AccessApproval(List.of("Grower", "Starter"), kg(120), from, to)));
    }

    private void receive(String feedType, double kg) {
        as(OPERATOR, () -> stock.receive(feedType, kg(kg), "po-1"));
    }

    private void price(String feedType, String price) {
        String itemId = item(feedType).getId();
        as(OPERATOR, () -> stock.updateSettings(itemId, new BigDecimal(price), null));
    }

    private StockItem item(String feedType) {
        return as(OPERATOR, () -> items.findByFeedKey(feedType.toLowerCase()).orElseThrow());
    }

    private BigDecimal available(String companyId) {
        return as(OPERATOR, () -> reservations.available(companyId, item("Grower")));
    }

    private BigDecimal reservation(String companyId) {
        return jdbc.queryForObject("select coalesce(sum(r.reserved_kg), 0) from warehouse.reservations r "
                + "join warehouse.stock_items i on i.id = r.stock_item_id where r.tenant_id = ? "
                + "and i.feed_key = 'grower'", BigDecimal.class, companyId);
    }

    private BigDecimal onHand(String feedType) {
        return jdbc.queryForObject("select on_hand_kg from warehouse.stock_items where feed_key = ?",
                BigDecimal.class, feedType.toLowerCase());
    }

    private BigDecimal netKg(FeedAccess access, LocalDate date) {
        return jdbc.queryForObject("select coalesce(sum(kg - returned_kg), 0) from warehouse.feed_issues "
                + "where access_id = ? and feeding_date = ?", BigDecimal.class, access.getId(), date);
    }

    private int issueCount() {
        return jdbc.queryForObject("select count(*) from warehouse.feed_issues", Integer.class);
    }

    private static <T> T as(Caller caller, Supplier<T> work) {
        Caller before = CallerContext.get();
        CallerContext.set(caller);
        try {
            return caller.operator() || caller.system() ? OperatorScope.call(work) : work.get();
        } finally {
            CallerContext.set(before);
        }
    }

    /** Runs {@code second} while {@code first}'s transaction holds its locks, and commits first once second waits. */
    private <T> T whileUncommitted(Caller firstCaller, Supplier<?> first, Caller secondCaller, Supplier<T> second) {
        CountDownLatch done = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            CompletableFuture<?> one = CompletableFuture.supplyAsync(() -> as(firstCaller, () ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        Object result = first.get();
                        done.countDown();
                        await(commit);
                        return result;
                    })), threads);
            await(done);
            CompletableFuture<T> two = CompletableFuture.supplyAsync(() -> as(secondCaller, second), threads);
            try {
                awaitALockWait(two);
            } finally {
                commit.countDown();
            }
            one.join();
            return two.join();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns once a database session waits for a lock, or the work ends without having to. */
    private void awaitALockWait(CompletableFuture<?> work) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!work.isDone() && jdbc.queryForObject(
                "select count(*) from pg_stat_activity where wait_event_type = 'Lock'", Integer.class) == 0) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            Thread.onSpinWait();
        }
    }
}
