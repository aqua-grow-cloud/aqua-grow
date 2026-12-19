package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.dto.AvailabilityResponse;
import com.aquagrow.warehouse.dto.ReservationResponse;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import({ReservationService.class, StockService.class, CompanyService.class})
class ReservationServiceTest {

    private static final Caller OPERATOR = new Caller("operator", "operator", "Warehouse", true, false);
    private static final Caller C1 = new Caller("c1", "c1", "Blue Farm", false, false);

    @Autowired ReservationService reservations;
    @Autowired StockService stock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        clear();
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ACTIVE', 0), ('c2', 'Green Farm', 'ENROLLED', 0)");
        as(OPERATOR, () -> stock.receive("Grower", kg(100), "po-1"));
        as(OPERATOR, () -> stock.receive("Starter", kg(30), "po-2"));
    }

    @AfterEach
    void tearDown() {
        CallerContext.clear();
        clear();
    }

    private void clear() {
        for (String table : List.of("reservations", "stock_movements", "stock_items", "companies")) {
            jdbc.update("delete from warehouse." + table);
        }
    }

    @Test
    void reservationsTogetherCannotExceedTheStock() {
        set("c1", "Grower", 60);

        assertThatThrownBy(() -> set("c2", "Grower", 41)).isInstanceOf(BusinessException.class);
        set("c2", "Grower", 40);
        // A company's own reservation can be changed within what the others leave
        set("c1", "grower ", 55);
        assertThatThrownBy(() -> set("c1", "Grower", 61)).isInstanceOf(BusinessException.class);
        set("c1", "Grower", 0);

        assertThat(reserved("c1")).isEqualByComparingTo(kg(0));
        assertThat(reserved("c2")).isEqualByComparingTo(kg(40));
        assertThat(jdbc.queryForObject("select count(*) from warehouse.reservations", Integer.class)).isEqualTo(2);
    }

    @Test
    void anInvalidReservationIsRefused() {
        assertThatThrownBy(() -> set("c9", "Grower", 1)).hasMessageContaining("not enrolled");
        assertThatThrownBy(() -> set("c1", "Finisher", 1)).hasMessageContaining("no stock");
        assertThatThrownBy(() -> as(OPERATOR, () -> reservations.setReservation("c1", "Grower", kg(-1))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(OPERATOR, () -> reservations.setReservation("c1", "Grower", null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(OPERATOR, () -> reservations.setReservation("c1", "Grower",
                new BigDecimal("1.0001")))).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("select count(*) from warehouse.reservations", Integer.class)).isZero();
    }

    @Test
    void onlyTheOperatorReserves() {
        assertThatThrownBy(() -> as(C1, () -> reservations.setReservation("c1", "Grower", kg(10))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(C1, () -> reservations.findAll())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anAdjustmentCannotTakeStockBelowWhatIsReserved() {
        set("c1", "Grower", 60);

        assertThatThrownBy(() -> as(OPERATOR, () -> stock.adjust("Grower", kg(-41), "count")))
                .hasMessageContaining("reserved");
        as(OPERATOR, () -> stock.adjust("Grower", kg(-40), "count"));

        assertThat(onHand()).isEqualByComparingTo(kg(60));
        // Upward corrections are never held back
        as(OPERATOR, () -> stock.adjust("Grower", kg(5), "found"));
        assertThat(onHand()).isEqualByComparingTo(kg(65));
    }

    @Test
    void aCompanySeesItsReservationPlusTheUnreservedStockOfEachFeedType() {
        set("c1", "Grower", 60);
        set("c2", "Starter", 10);

        assertThat(as(OPERATOR, () -> reservations.availabilityFor("c1")))
                .usingRecursiveFieldByFieldElementComparator(
                        org.assertj.core.api.recursive.comparison.RecursiveComparisonConfiguration.builder()
                                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class).build())
                .containsExactly(new AvailabilityResponse("Grower", kg(100)),
                        new AvailabilityResponse("Starter", kg(20)));
        assertThat(as(OPERATOR, () -> reservations.availabilityFor("c2")))
                .extracting(a -> a.availableKg().intValue()).containsExactly(40, 30);
    }

    @Test
    void theOperatorListsEveryReservationWithTheCompanysName() {
        set("c1", "Grower", 60);
        set("c2", "Starter", 10);

        assertThat(as(OPERATOR, () -> reservations.findAll()))
                .extracting(ReservationResponse::companyName, ReservationResponse::feedType,
                        r -> r.reservedKg().intValue())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Blue Farm", "Grower", 60),
                        org.assertj.core.groups.Tuple.tuple("Green Farm", "Starter", 10));
    }

    private void set(String companyId, String feedType, long kg) {
        as(OPERATOR, () -> reservations.setReservation(companyId, feedType, kg(kg)));
    }

    private BigDecimal reserved(String companyId) {
        return jdbc.queryForObject("select coalesce(sum(reserved_kg), 0) from warehouse.reservations "
                + "where tenant_id = ?", BigDecimal.class, companyId);
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select on_hand_kg from warehouse.stock_items where feed_key = 'grower'",
                BigDecimal.class);
    }

    private static BigDecimal kg(long value) {
        return BigDecimal.valueOf(value).setScale(3);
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
