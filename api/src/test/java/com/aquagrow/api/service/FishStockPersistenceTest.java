package com.aquagrow.api.service;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Stock changes checked against a real database: mocks cannot show what actually gets persisted. */
@DataJpaTest
@TestPropertySource(locations = "classpath:application-test.properties")
@Import({HarvestService.class, FishStockBalanceService.class})
class FishStockPersistenceTest {

    private static final String TENANT = "tenant-1";

    @Autowired private HarvestService harvestService;
    @Autowired private FishStockBalanceService fishStockBalanceService;
    @Autowired private HarvestLogRepository harvestLogRepository;
    @Autowired private FishStockEventRepository fishStockEventRepository;
    @Autowired private FishStockBalanceRepository fishStockBalanceRepository;
    @Autowired private FishTypeRepository fishTypeRepository;
    @Autowired private TestEntityManager entityManager;

    private String fishTypeId;

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(TENANT);
        fishTypeId = fishTypeRepository.save(FishType.builder()
                .name("Vannamei").cultivationType(CultivationType.SHRIMP).tenantId(TENANT).build()).getId();
        fishStockBalanceRepository.save(FishStockBalance.builder()
                .tenantId(TENANT).pondId("pond-1").fishTypeId(fishTypeId).balance(100).build());
        flushAndClear();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void deleteHarvestLog_removesLogAndEventAndRestoresBalance() {
        String id = recordHarvest(30);

        harvestService.deleteHarvestLog(id);
        flushAndClear();

        assertThat(harvestLogRepository.findById(id)).isEmpty();
        assertThat(fishStockEventRepository.findAll()).isEmpty();
        assertThat(balance()).isEqualTo(100);
    }

    @Test
    void adjustBalance_keepsTheStockEventSavedJustBeforeIt() {
        fishStockEventRepository.save(FishStockEvent.builder()
                .pondId("pond-1").batchId("batch-1").date(LocalDate.now()).type(FishStockEventType.MORTALITY)
                .fishTypeId(fishTypeId).quantityDelta(-5).tenantId(TENANT).build());

        fishStockBalanceService.adjustBalance(TENANT, "pond-1", fishTypeId, -5);
        flushAndClear();

        assertThat(fishStockEventRepository.findAll()).hasSize(1);
        assertThat(balance()).isEqualTo(95);
    }

    @Test
    void adjustBalance_belowZero_isRejected() {
        assertThatThrownBy(() -> fishStockBalanceService.adjustBalance(TENANT, "pond-1", fishTypeId, -101))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> fishStockBalanceService.adjustBalance(TENANT, "pond-2", fishTypeId, -1))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void updateHarvestLog_countIncrease_deductsBalanceAndUpdatesEvent() {
        String id = recordHarvest(30);

        harvestService.updateHarvestLog(id, harvest(45));
        flushAndClear();

        assertThat(balance()).isEqualTo(55);
        assertThat(eventDelta()).isEqualTo(-45);
        assertThat(harvestLogRepository.findById(id)).get().extracting(HarvestLog::getCount).isEqualTo(45);
    }

    @Test
    void updateHarvestLog_countDecrease_restoresBalance() {
        String id = recordHarvest(30);

        harvestService.updateHarvestLog(id, harvest(10));
        flushAndClear();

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

    /** 10 kg over 20 fish is 500 g each, so a basic rate of 100 drops by 500 x 0.02. */
    @Test
    void harvestUnderOneKilo_appliesTheRateReduction_whenClientSendsNoAverageWeight() {
        fishTypeId = fishTypeRepository.save(FishType.builder()
                .name("Rohu").cultivationType(CultivationType.OTHER).tenantId(TENANT).build()).getId();
        fishStockBalanceRepository.save(FishStockBalance.builder()
                .tenantId(TENANT).pondId("pond-1").fishTypeId(fishTypeId).balance(100).build());

        String id = recordHarvest(20);
        assertRate(id, 500.0, 90.0);

        harvestService.updateHarvestLog(id, harvest(40));
        flushAndClear();
        assertRate(id, 250.0, 85.0);
    }

    private void assertRate(String id, double avgWeightGrams, double finalRate) {
        HarvestLog saved = harvestLogRepository.findById(id).orElseThrow();
        assertThat(saved.getAvgWeightGrams()).isEqualTo(avgWeightGrams);
        assertThat(saved.getFinalRate()).isEqualTo(finalRate);
    }

    private String recordHarvest(int count) {
        String id = harvestService.recordHarvest(harvest(count)).getId();
        flushAndClear();
        return id;
    }

    private HarvestLog harvest(int count) {
        return HarvestLog.builder()
                .pondId("pond-1").batchId("batch-1").fishTypeId(fishTypeId).date(LocalDate.now())
                .count(count).biomassWeight(10.0).basicRate(100.0).isFinal(false).build();
    }

    private int balance() {
        return fishStockBalanceRepository.findByTenantIdAndPondIdAndFishTypeId(TENANT, "pond-1", fishTypeId)
                .orElseThrow().getBalance();
    }

    private int eventDelta() {
        return fishStockEventRepository.findAll().getFirst().getQuantityDelta();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
