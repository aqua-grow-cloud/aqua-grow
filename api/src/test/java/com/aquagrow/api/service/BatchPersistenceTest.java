package com.aquagrow.api.service;

import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mockStatic;

/** Batch changes as committed to the database: what the caller is told was saved must be there. */
@PostgresTest
@Import({BatchService.class, FishStockBalanceService.class})
class BatchPersistenceTest {

    private static final String TENANT = "tenant-1";

    @Autowired private BatchService batchService;
    @Autowired private BatchRepository batchRepository;
    @Autowired private PondRepository pondRepository;
    @Autowired private FishTypeRepository fishTypeRepository;
    @Autowired private FishStockEventRepository fishStockEventRepository;
    @Autowired private FishStockBalanceRepository fishStockBalanceRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    private String pondId;
    private String otherPondId;
    private String rohuId;
    private String catlaId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE harvest_logs, fish_stock_events, fish_stock_balances, "
                + "fish_seeds, batches, ponds, fish_types CASCADE");
        TenantContext.setTenantId(TENANT);
        pondId = pond("P1");
        otherPondId = pond("P2");
        rohuId = fishType("Rohu");
        catlaId = fishType("Catla");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void createBatch_persistsBatchEverySeedAndEveryEvent() {
        String batchId = createBatch().getId();

        assertThat(batchRepository.count()).isEqualTo(1);
        assertThat(seeds(batchId)).extracting(FishSeed::getQuantity).containsExactlyInAnyOrder(100, 50);
        assertThat(events()).extracting(FishStockEvent::getType, FishStockEvent::getQuantityDelta)
                .containsExactlyInAnyOrder(tuple(FishStockEventType.SEED, 100), tuple(FishStockEventType.SEED, 50));
        assertThat(balance(pondId, rohuId)).isEqualTo(100);
        assertThat(balance(pondId, catlaId)).isEqualTo(50);
    }

    @Test
    void addFishSeed_persistsTheSeedAndItsEvent() {
        String batchId = createBatch().getId();

        batchService.addFishSeed(batchId, seed(rohuId, 40));

        assertThat(seeds(batchId)).hasSize(3);
        assertThat(events()).hasSize(3);
        assertThat(balance(pondId, rohuId)).isEqualTo(140);
    }

    @Test
    void logMortality_persistsTheEvent() {
        String batchId = createBatch().getId();

        batchService.logMortality(batchId, seedOf(batchId, rohuId).getId(), 5, LocalDate.now(), null);

        assertThat(events()).extracting(FishStockEvent::getType, FishStockEvent::getQuantityDelta)
                .contains(tuple(FishStockEventType.MORTALITY, -5));
        assertThat(balance(pondId, rohuId)).isEqualTo(95);
    }

    @Test
    void moveFishSeed_persistsSeedSplitAndBothTransferEvents() {
        String batchId = createBatch().getId();

        batchService.moveFishSeed(batchId, seedOf(batchId, rohuId).getId(), otherPondId, 10);

        assertThat(seeds(batchId)).extracting(FishSeed::getPondId, FishSeed::getQuantity)
                .containsExactlyInAnyOrder(tuple(pondId, 90), tuple(pondId, 50), tuple(otherPondId, 10));
        assertThat(events()).extracting(FishStockEvent::getType, FishStockEvent::getQuantityDelta)
                .contains(tuple(FishStockEventType.TRANSFER_OUT, -10), tuple(FishStockEventType.TRANSFER_IN, 10));
        assertThat(balance(pondId, rohuId)).isEqualTo(90);
        assertThat(balance(otherPondId, rohuId)).isEqualTo(10);
    }

    @Test
    void moveFishSeed_datesBothEventsOnTheFarmsDay() {
        String batchId = createBatch().getId();
        LocalDate farmsDay = LocalDate.of(2020, 2, 29);

        try (MockedStatic<FarmDay> day = mockStatic(FarmDay.class)) {
            day.when(FarmDay::today).thenReturn(farmsDay);
            batchService.moveFishSeed(batchId, seedOf(batchId, rohuId).getId(), otherPondId, 10);
        }

        assertThat(events()).extracting(FishStockEvent::getType, FishStockEvent::getDate)
                .contains(tuple(FishStockEventType.TRANSFER_OUT, farmsDay), tuple(FishStockEventType.TRANSFER_IN, farmsDay));
    }

    private Batch createBatch() {
        return batchService.createBatch(Batch.builder()
                .name("B1")
                .stockingDate(LocalDate.now())
                .fishSeeds(new ArrayList<>(List.of(seed(rohuId, 100), seed(catlaId, 50))))
                .build());
    }

    private FishSeed seed(String fishTypeId, int quantity) {
        return FishSeed.builder()
                .pondId(pondId).fishTypeId(fishTypeId).quantity(quantity).date(LocalDate.now()).build();
    }

    private String pond(String name) {
        return pondRepository.save(Pond.builder().name(name).status("Active").tenantId(TENANT).build()).getId();
    }

    private String fishType(String name) {
        return fishTypeRepository.save(FishType.builder()
                .name(name).cultivationType(CultivationType.OTHER).tenantId(TENANT).build()).getId();
    }

    private List<FishSeed> seeds(String batchId) {
        return new TransactionTemplate(transactionManager).execute(
                status -> List.copyOf(batchRepository.findById(batchId).orElseThrow().getFishSeeds()));
    }

    private FishSeed seedOf(String batchId, String fishTypeId) {
        return seeds(batchId).stream().filter(s -> s.getFishTypeId().equals(fishTypeId)).findFirst().orElseThrow();
    }

    private List<FishStockEvent> events() {
        return fishStockEventRepository.findAll();
    }

    private int balance(String pond, String fishTypeId) {
        return fishStockBalanceRepository.findByTenantIdAndPondIdAndFishTypeId(TENANT, pond, fishTypeId)
                .orElseThrow().getBalance();
    }
}
