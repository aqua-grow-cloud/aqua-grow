package com.aquagrow.api.repository;

import com.aquagrow.api.model.FishStockBalance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.TestPropertySource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@TestPropertySource(locations = "classpath:application-test.properties")
class FishStockBalanceRepositoryTest {

    @Autowired
    private FishStockBalanceRepository fishStockBalanceRepository;

    @BeforeEach
    void setUp() {
        FishStockBalance balance = FishStockBalance.builder()
                .tenantId("root-farm")
                .pondId("pond-1")
                .fishTypeId("type-1")
                .balance(100)
                .build();
        fishStockBalanceRepository.save(balance);
    }

    @Test
    void findByTenantIdAndPondIdAndFishTypeId_returnsExpectedRow() {
        Optional<FishStockBalance> found = fishStockBalanceRepository
                .findByTenantIdAndPondIdAndFishTypeId("root-farm", "pond-1", "type-1");

        assertThat(found).isPresent();
        assertThat(found.get().getBalance()).isEqualTo(100);
    }

    @Test
    void deductBalance_withSufficientBalance_returnsOneAndDeducts() {
        int updated = fishStockBalanceRepository.deductBalance("root-farm", "pond-1", "type-1", 30);

        assertThat(updated).isEqualTo(1);
        Optional<FishStockBalance> balance = fishStockBalanceRepository
                .findByTenantIdAndPondIdAndFishTypeId("root-farm", "pond-1", "type-1");
        assertThat(balance).isPresent();
        assertThat(balance.get().getBalance()).isEqualTo(70);
    }

    @Test
    void deductBalance_withInsufficientBalance_returnsZero() {
        int updated = fishStockBalanceRepository.deductBalance("root-farm", "pond-1", "type-1", 500);

        assertThat(updated).isEqualTo(0);
        Optional<FishStockBalance> balance = fishStockBalanceRepository
                .findByTenantIdAndPondIdAndFishTypeId("root-farm", "pond-1", "type-1");
        assertThat(balance.get().getBalance()).isEqualTo(100);
    }

    @Test
    void deductBalance_withWrongTenant_returnsZero() {
        int updated = fishStockBalanceRepository.deductBalance("other-tenant", "pond-1", "type-1", 10);

        assertThat(updated).isEqualTo(0);
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void deductBalance_underConcurrentOverLimitRequests_onlyOneSucceeds() throws Exception {
        // Runs outside @DataJpaTest's rolled-back wrapping transaction: worker
        // threads use separate connections and must see committed data, which
        // the default transactional test setup would otherwise hide from them.
        // Uses its own ids and cleans up at the end, since nothing here is
        // rolled back automatically.
        try {
            FishStockBalance seed = FishStockBalance.builder()
                    .tenantId("tenant-concurrent").pondId("pond-concurrent").fishTypeId("type-concurrent")
                    .balance(100)
                    .build();
            fishStockBalanceRepository.save(seed);

            // Two threads each request 60 against a balance of 100 — individually
            // fine, but together they'd overdraw to -20 if not serialized (NFR-004).
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            java.util.concurrent.CountDownLatch readyLatch = new java.util.concurrent.CountDownLatch(2);
            java.util.concurrent.CountDownLatch goLatch = new java.util.concurrent.CountDownLatch(1);

            java.util.concurrent.Callable<Integer> attempt = () -> {
                readyLatch.countDown();
                goLatch.await();
                return fishStockBalanceRepository.deductBalance(
                        "tenant-concurrent", "pond-concurrent", "type-concurrent", 60);
            };

            java.util.concurrent.Future<Integer> f1 = pool.submit(attempt);
            java.util.concurrent.Future<Integer> f2 = pool.submit(attempt);
            readyLatch.await();
            goLatch.countDown();

            int result1 = f1.get();
            int result2 = f2.get();
            pool.shutdown();

            assertThat(result1 + result2).isEqualTo(1); // exactly one of the two succeeded
            Optional<FishStockBalance> balance = fishStockBalanceRepository
                    .findByTenantIdAndPondIdAndFishTypeId("tenant-concurrent", "pond-concurrent", "type-concurrent");
            assertThat(balance).isPresent();
            assertThat(balance.get().getBalance()).isEqualTo(40); // 100 - 60, the losing attempt changed nothing
        } finally {
            fishStockBalanceRepository.deleteAll();
        }
    }
}
