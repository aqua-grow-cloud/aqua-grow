package com.aquagrow.api.service;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.security.TenantIsolationException;
import com.aquagrow.api.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Stock changes checked against a real database: mocks cannot show what actually gets persisted. */
@PostgresTest
@Import({HarvestService.class, FishStockBalanceService.class})
class FishStockPersistenceTest {

    private static final String TENANT = "tenant-1";

    @Autowired private HarvestService harvestService;
    @Autowired private FishStockBalanceService fishStockBalanceService;
    @Autowired private HarvestLogRepository harvestLogRepository;
    @Autowired private FishStockEventRepository fishStockEventRepository;
    @Autowired private FishStockBalanceRepository fishStockBalanceRepository;
    @Autowired private FishTypeRepository fishTypeRepository;
    @Autowired private PondRepository pondRepository;
    @Autowired private BatchRepository batchRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    private String fishTypeId;
    private String pondId;
    private String batchId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE harvest_logs, fish_stock_events, fish_stock_balances, "
                + "fish_seeds, batches, ponds, fish_types CASCADE");
        TenantContext.setTenantId(TENANT);
        pondId = pondRepository.save(Pond.builder().name("P1").status("Active").tenantId(TENANT).build()).getId();
        batchId = batchRepository.save(Batch.builder()
                .name("B1").tenantId(TENANT).stockingDate(LocalDate.now()).build()).getId();
        fishTypeId = fishTypeRepository.save(FishType.builder()
                .name("Vannamei").cultivationType(CultivationType.SHRIMP).tenantId(TENANT).build()).getId();
        fishStockBalanceRepository.save(FishStockBalance.builder()
                .tenantId(TENANT).pondId(pondId).fishTypeId(fishTypeId).balance(100).build());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void deleteHarvestLog_removesLogAndEventAndRestoresBalance() {
        String id = recordHarvest(30);

        harvestService.deleteHarvestLog(id);

        assertThat(harvestLogRepository.findById(id)).isEmpty();
        assertThat(fishStockEventRepository.findAll()).isEmpty();
        assertThat(balance()).isEqualTo(100);
    }

    @Test
    void adjustBalance_keepsTheStockEventSavedJustBeforeIt() {
        // One transaction, as in the services: the event is still pending when the balance query clears.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            fishStockEventRepository.save(FishStockEvent.builder()
                    .pondId(pondId).batchId(batchId).date(LocalDate.now()).type(FishStockEventType.MORTALITY)
                    .fishTypeId(fishTypeId).quantityDelta(-5).tenantId(TENANT).build());
            fishStockBalanceService.adjustBalance(TENANT, pondId, fishTypeId, -5);
        });

        assertThat(fishStockEventRepository.findAll()).hasSize(1);
        assertThat(balance()).isEqualTo(95);
    }

    @Test
    void adjustBalance_belowZero_isRejected() {
        assertThatThrownBy(() -> fishStockBalanceService.adjustBalance(TENANT, pondId, fishTypeId, -101))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> fishStockBalanceService.adjustBalance(TENANT, "pond-2", fishTypeId, -1))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void adjustBalance_forAnotherTenant_isRefusedAndCreatesNothing() {
        assertThatThrownBy(() -> fishStockBalanceService.adjustBalance("tenant-2", pondId, fishTypeId, 50))
                .isInstanceOf(TenantIsolationException.class);
        assertThat(fishStockBalanceRepository.findByTenantIdAndPondIdAndFishTypeId("tenant-2", pondId, fishTypeId))
                .isEmpty();
    }

    /** Both callers can find no row yet; neither may fail and neither quantity may be lost. */
    @Test
    void adjustBalance_concurrentFirstStocking_keepsBoth() throws Exception {
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (int attempt = 0; attempt < 20; attempt++) {
                String pond = pondRepository.save(Pond.builder()
                        .name("Race " + attempt).status("Active").tenantId(TENANT).build()).getId();
                CountDownLatch start = new CountDownLatch(1);
                Runnable stock = () -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        throw new IllegalStateException(e);
                    }
                    fishStockBalanceService.adjustBalance(TENANT, pond, fishTypeId, 50);
                };
                Future<?> first = executor.submit(stock);
                Future<?> second = executor.submit(stock);
                start.countDown();
                first.get(10, TimeUnit.SECONDS);
                second.get(10, TimeUnit.SECONDS);

                assertThat(fishStockBalanceRepository.findByTenantIdAndPondIdAndFishTypeId(TENANT, pond, fishTypeId))
                        .get().extracting(FishStockBalance::getBalance).isEqualTo(100);
            }
        }
    }

    @Test
    void updateHarvestLog_countIncrease_deductsBalanceAndUpdatesEvent() {
        String id = recordHarvest(30);

        harvestService.updateHarvestLog(id, harvest(45));

        assertThat(balance()).isEqualTo(55);
        assertThat(eventDelta()).isEqualTo(-45);
        assertThat(harvestLogRepository.findById(id)).get().extracting(HarvestLog::getCount).isEqualTo(45);
    }

    @Test
    void updateHarvestLog_countDecrease_restoresBalance() {
        String id = recordHarvest(30);

        harvestService.updateHarvestLog(id, harvest(10));

        assertThat(balance()).isEqualTo(90);
        assertThat(eventDelta()).isEqualTo(-10);
    }

    @Test
    void updateHarvestLog_beyondAvailableStock_isRejected() {
        String id = recordHarvest(30);

        assertThatThrownBy(() -> harvestService.updateHarvestLog(id, harvest(131)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("exceeds available stock");
    }

    @Test
    void updateHarvestLog_anotherBatch_movesTheEventToIt() {
        String id = recordHarvest(30);
        String otherBatchId = batchRepository.save(Batch.builder()
                .name("B2").tenantId(TENANT).stockingDate(LocalDate.now()).build()).getId();
        HarvestLog update = harvest(30);
        update.setBatchId(otherBatchId);

        harvestService.updateHarvestLog(id, update);

        assertThat(fishStockEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getType()).isEqualTo(FishStockEventType.HARVEST);
            assertThat(event.getReferenceId()).isEqualTo(id);
            assertThat(event.getBatchId()).isEqualTo(otherBatchId);
            assertThat(event.getQuantityDelta()).isEqualTo(-30);
        });
        assertThat(balance()).isEqualTo(70);
    }

    /** The event must name a batch, so it keeps the one it has. */
    @Test
    void updateHarvestLog_noBatch_keepsTheEventsBatch() {
        String id = recordHarvest(30);
        HarvestLog update = harvest(30);
        update.setBatchId(null);

        harvestService.updateHarvestLog(id, update);

        assertThat(fishStockEventRepository.findAll()).singleElement()
                .extracting(FishStockEvent::getBatchId).isEqualTo(batchId);
    }

    /** Saving merges into the loaded harvest, so without the guard this reopens the new batch, not the closed one. */
    @Test
    void updateHarvestLog_finalHarvestToAnotherBatch_isRefusedAndChangesNothing() {
        addSeed(batchId, "Active");
        String otherBatchId = batchRepository.save(Batch.builder()
                .name("B2").tenantId(TENANT).stockingDate(LocalDate.now()).build()).getId();
        addSeed(otherBatchId, "Harvested");
        HarvestLog finalHarvest = harvest(30);
        finalHarvest.setIsFinal(true);
        String id = harvestService.recordHarvest(finalHarvest).getId();
        HarvestLog update = harvest(45);
        update.setBatchId(otherBatchId);

        assertThatThrownBy(() -> harvestService.updateHarvestLog(id, update))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Remove the final mark first");

        assertThat(harvestLogRepository.findById(id)).get().satisfies(log -> {
            assertThat(log.getBatchId()).isEqualTo(batchId);
            assertThat(log.getIsFinal()).isTrue();
            assertThat(log.getCount()).isEqualTo(30);
        });
        assertThat(fishStockEventRepository.findAll()).singleElement()
                .extracting(FishStockEvent::getBatchId).isEqualTo(batchId);
        assertThat(eventDelta()).isEqualTo(-30);
        assertThat(balance()).isEqualTo(70);
        assertThat(seedStatus(batchId)).isEqualTo("Harvested");
        assertThat(seedStatus(otherBatchId)).isEqualTo("Harvested");
        assertThat(pondRepository.findById(pondId)).get().extracting(Pond::getCurrentBatchId).isNull();
    }

    private void addSeed(String batch, String status) {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                batchRepository.findById(batch).orElseThrow().getFishSeeds().add(FishSeed.builder()
                        .tenantId(TENANT).pondId(pondId).fishTypeId(fishTypeId).status(status).build()));
    }

    private String seedStatus(String batch) {
        return jdbcTemplate.queryForObject("SELECT status FROM fish_seeds WHERE batch_id = ?", String.class, batch);
    }

    /** 10 kg over 20 fish is 500 g each, so a basic rate of 100 drops by 500 x 0.02. */
    @Test
    void harvestUnderOneKilo_appliesTheRateReduction_whenClientSendsNoAverageWeight() {
        fishTypeId = fishTypeRepository.save(FishType.builder()
                .name("Rohu").cultivationType(CultivationType.OTHER).tenantId(TENANT).build()).getId();
        fishStockBalanceRepository.save(FishStockBalance.builder()
                .tenantId(TENANT).pondId(pondId).fishTypeId(fishTypeId).balance(100).build());

        String id = recordHarvest(20);
        assertRate(id, 500.0, 90.0);

        harvestService.updateHarvestLog(id, harvest(40));
        assertRate(id, 250.0, 85.0);
    }

    private void assertRate(String id, double avgWeightGrams, double finalRate) {
        HarvestLog saved = harvestLogRepository.findById(id).orElseThrow();
        assertThat(saved.getAvgWeightGrams()).isEqualTo(avgWeightGrams);
        assertThat(saved.getFinalRate()).isEqualTo(finalRate);
    }

    private String recordHarvest(int count) {
        String id = harvestService.recordHarvest(harvest(count)).getId();
        return id;
    }

    private HarvestLog harvest(int count) {
        return HarvestLog.builder()
                .pondId(pondId).batchId(batchId).fishTypeId(fishTypeId).date(LocalDate.now())
                .count(count).biomassWeight(10.0).basicRate(100.0).isFinal(false).build();
    }

    private int balance() {
        return fishStockBalanceRepository.findByTenantIdAndPondIdAndFishTypeId(TENANT, pondId, fishTypeId)
                .orElseThrow().getBalance();
    }

    private int eventDelta() {
        return fishStockEventRepository.findAll().getFirst().getQuantityDelta();
    }
}
