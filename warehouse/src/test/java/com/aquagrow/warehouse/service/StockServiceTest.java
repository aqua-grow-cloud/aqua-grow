package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.MovementType;
import com.aquagrow.warehouse.model.StockItem;
import com.aquagrow.warehouse.model.StockMovement;
import com.aquagrow.warehouse.repository.StockItemRepository;
import com.aquagrow.warehouse.repository.StockMovementRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.security.TenantIsolationException;
import com.aquagrow.warehouse.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import(StockService.class)
class StockServiceTest {

    @Autowired StockService service;
    @Autowired StockItemRepository items;
    @Autowired StockMovementRepository movements;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate tx;

    @BeforeEach
    void emptyTheTables() {
        tx = new TransactionTemplate(transactionManager);
        clear();
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) "
                + "values ('c1', 'Farm c1', 'ACTIVE', 0), ('c2', 'Farm c2', 'ACTIVE', 0)");
        CallerContext.set(operator());
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
        clear();
    }

    private void clear() {
        jdbc.update("delete from warehouse.company_prices");
        jdbc.update("delete from warehouse.stock_movements");
        jdbc.update("delete from warehouse.stock_items");
        jdbc.update("delete from warehouse.companies");
    }

    private static Caller operator() {
        return new Caller("operator", "operator", "Warehouse", true, false);
    }

    private static Caller farm() {
        return new Caller("c1", "c1", "Farm c1", false, false);
    }

    private static BigDecimal kg(long value) {
        return BigDecimal.valueOf(value).setScale(3);
    }

    private static <T> T scoped(Supplier<T> work) {
        return OperatorScope.call(work);
    }

    private StockItem receive(String feedType, BigDecimal kg, String orderId) {
        return scoped(() -> service.receive(feedType, kg, orderId));
    }

    private StockItem adjust(String feedType, BigDecimal delta, String reason) {
        return scoped(() -> service.adjust(feedType, delta, reason));
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select on_hand_kg from warehouse.stock_items", BigDecimal.class);
    }

    private List<StockMovement> history() {
        return scoped(() -> service.movements(null, 0, 100));
    }

    @Test
    void oneFeedTypeIsOneStockRowHoweverItIsSpelled() {
        receive("Grower 3mm", kg(100), "o1");
        receive("grower 3mm ", kg(50), "o2");

        assertThat(scoped(() -> items.findAll())).singleElement().satisfies(item -> {
            assertThat(item.getOnHandKg()).isEqualTo(kg(150));
            assertThat(item.getFeedType()).isEqualTo("Grower 3mm");
            assertThat(item.getFeedKey()).isEqualTo("grower 3mm");
            assertThat(item.getTenantId()).isEqualTo("operator");
        });
    }

    @Test
    void refusedAdjustmentsChangeNothing() {
        receive("Grower 3mm", kg(100), "o1");
        receive("grower 3mm ", kg(50), "o2");

        assertThatThrownBy(() -> adjust("Grower 3mm", kg(-151), "count")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> adjust("Grower 3mm", kg(-1), " ")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> adjust("Grower 3mm", kg(-1), null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> adjust("Grower 3mm", kg(0), "count")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> adjust("Unknown", kg(1), "count")).isInstanceOf(BusinessException.class);

        assertThat(onHand()).isEqualTo(kg(150));
        assertThat(scoped(() -> movements.findAll())).hasSize(2);
    }

    @Test
    void everyChangeIsKeptAsHistoryNewestFirst() {
        receive("Grower", kg(100), "o1");
        adjust(" GROWER ", kg(-100), "  spoiled  ");

        assertThat(onHand()).isEqualTo(kg(0));
        assertThat(history()).extracting(StockMovement::getType, StockMovement::getDeltaKg,
                        StockMovement::getBalanceKg, StockMovement::getReference, StockMovement::getTenantId)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                MovementType.ADJUSTMENT, kg(-100), kg(0), "spoiled", "operator"),
                        org.assertj.core.groups.Tuple.tuple(
                                MovementType.RECEIPT, kg(100), kg(100), "o1", "operator"));
    }

    @Test
    void historyCanBeLimitedToOneFeedTypeAndPaged() {
        receive("Grower", kg(100), "o1");
        receive("Starter", kg(10), "o2");
        receive("Grower", kg(5), "o3");

        assertThat(scoped(() -> service.movements("grower ", 0, 100)))
                .extracting(StockMovement::getReference).containsExactly("o3", "o1");
        assertThat(scoped(() -> service.movements(null, 1, 2)))
                .extracting(StockMovement::getReference).containsExactly("o1");
    }

    @Test
    void aReceiptNeedsAFeedTypeAndAPositiveWeightInGrams() {
        assertThatThrownBy(() -> receive(" ", kg(1), "o")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> receive(null, kg(1), "o")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> receive("Grower", kg(0), "o")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> receive("Grower", kg(-1), "o")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> receive("Grower", null, "o")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> receive("Grower", new BigDecimal("1.0005"), "o"))
                .isInstanceOf(BusinessException.class);
        assertThat(scoped(() -> items.findAll())).isEmpty();
    }

    @Test
    void theCompanyPriceComesBeforeTheSellingPrice() {
        String id = receive("Grower", kg(100), "o1").getId();
        assertThat(scoped(() -> service.priceFor("c1", "Grower"))).isNull();

        scoped(() -> service.updateSettings(id, new BigDecimal("80.00"), kg(20)));
        scoped(() -> service.setCompanyPrice("c1", id, new BigDecimal("75.50")));
        scoped(() -> service.setCompanyPrice("c1", id, new BigDecimal("70.00")));

        assertThat(scoped(() -> service.priceFor("c1", " grower"))).isEqualByComparingTo("70");
        assertThat(scoped(() -> service.priceFor("c2", "Grower"))).isEqualByComparingTo("80");
        assertThat(jdbc.queryForList("select tenant_id from warehouse.company_prices", String.class))
                .containsExactly("operator");

        scoped(() -> {
            service.removeCompanyPrice("c1", id);
            return null;
        });
        assertThat(scoped(() -> service.priceFor("c1", "Grower"))).isEqualByComparingTo("80");
    }

    @Test
    void pricesAndThresholdsMustMakeSense() {
        String id = receive("Grower", kg(100), "o1").getId();
        BigDecimal price = new BigDecimal("80.00");

        assertThatThrownBy(() -> scoped(() -> service.updateSettings(id, new BigDecimal("-1"), null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> service.updateSettings(id, price, kg(-1))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> service.updateSettings(id, new BigDecimal("1.005"), null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> service.updateSettings("nothing", price, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> service.setCompanyPrice("stranger", id, price)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> service.setCompanyPrice("c1", id, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> scoped(() -> service.priceFor("c1", "Unknown")))
                .isInstanceOf(BusinessException.class);
    }

    /** How a draw uses it: a company is signed in, and the draw service works inside the operator scope. */
    @Test
    void aDrawForACompanyLocksAndMovesTheOperatorsStock() {
        receive("Grower", kg(100), "o1");
        CallerContext.set(farm());

        scoped(() -> tx.execute(status -> {
            service.move(service.lockByFeedType("grower "), kg(-30), MovementType.ISSUE, "issue-1");
            return null;
        }));

        assertThat(onHand()).isEqualTo(kg(70));
        assertThat(jdbc.queryForList("select tenant_id from warehouse.stock_movements", String.class))
                .containsOnly("operator");
        assertThat(items.findAll()).isEmpty();
    }

    @Test
    void aCompanyCannotTouchStockOutsideTheOperatorScope() {
        receive("Grower", kg(100), "o1");
        CallerContext.set(farm());

        assertThatThrownBy(() -> service.receive("Starter", kg(1), "o2"))
                .isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> service.adjust("Grower", kg(-1), "mine now"))
                .isInstanceOf(BusinessException.class);
        assertThat(onHand()).isEqualTo(kg(100));
    }

    @Test
    void stockIsOnlyLockedOrMovedInsideATransaction() {
        StockItem item = receive("Grower", kg(100), "o1");

        assertThatThrownBy(() -> service.lockByFeedType("Grower"))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> service.move(item, kg(-1), MovementType.ISSUE, "i"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    /** A draw may price or check an item before it locks it; the lock must still see what is committed by then. */
    @Test
    void aLockSeesTheStockAsItIsNowEvenIfTheTransactionReadItEarlier() {
        receive("Grower", kg(100), "o1");

        scoped(() -> tx.execute(status -> {
            service.priceFor("c1", "Grower");
            CompletableFuture.runAsync(() -> adjust("Grower", kg(-40), "count")).join();
            service.move(service.lockByFeedType("Grower"), kg(-10), MovementType.ISSUE, "issue-1");
            return null;
        }));

        assertThat(onHand()).isEqualTo(kg(50));
    }

    @Test
    void lockingAgainInOneTransactionKeepsItsOwnChanges() {
        receive("Grower", kg(100), "o1");

        scoped(() -> tx.execute(status -> {
            service.move(service.lockByFeedType("Grower"), kg(-10), MovementType.ISSUE, "issue-1");
            service.move(service.lockByFeedType("Grower"), kg(-20), MovementType.ISSUE, "issue-2");
            return null;
        }));

        assertThat(onHand()).isEqualTo(kg(70));
    }

    @Test
    void changesMadeAtTheSameTimeAreAllCountedAndNeverGoBelowZero() {
        receive("Grower", kg(100), "o1");

        int refused = 0;
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<CompletableFuture<Boolean>> attempts = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                attempts.add(CompletableFuture.supplyAsync(() -> {
                    CallerContext.set(operator());
                    try {
                        adjust("Grower", kg(-30), "count");
                        return true;
                    } catch (BusinessException e) {
                        return false;
                    } finally {
                        CallerContext.clear();
                    }
                }, pool));
            }
            for (var attempt : attempts) {
                refused += attempt.join() ? 0 : 1;
            }
        }

        assertThat(refused).isEqualTo(5);
        assertThat(onHand()).isEqualTo(kg(10));
        assertThat(scoped(() -> movements.findAll())).hasSize(4);
    }
}
