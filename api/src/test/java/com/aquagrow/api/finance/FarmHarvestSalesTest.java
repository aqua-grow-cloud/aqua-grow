package com.aquagrow.api.finance;

import com.aquagrow.api.model.HarvestLog;
import com.aquagrow.api.repository.HarvestLogRepository;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import com.aquagrow.finance.contract.HarvestSale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Finance's request threads carry no company, so none is bound here unless a test says so. */
@PostgresTest
@Import(FarmHarvestSales.class)
class FarmHarvestSalesTest {

    @Autowired
    private FarmHarvestSales sales;

    @Autowired
    private HarvestLogRepository repository;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        repository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void givesOnlyTheNamedCompanysHarvests() {
        String first = save("t1", 10.0);
        String second = save("t1", 20.0);
        save("t2", 30.0);

        assertThat(sales.of("t1")).extracting(HarvestSale::id).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void anotherCompanysHarvestIsNotFound() {
        String id = save("t1", 10.0);

        assertThat(sales.find("t2", id)).isEmpty();
    }

    @Test
    void findsTheCompanysOwnHarvestWithWhatFinanceSees() {
        String id = repository.save(HarvestLog.builder().tenantId("t1").date(LocalDate.of(2026, 5, 4))
                .buyer("Invented Buyer").batchId("batch-1").pondId("pond-1").biomassWeight(12.5).revenue(1500.0)
                .build()).getId();

        assertThat(sales.find("t1", id)).contains(new HarvestSale(id, LocalDate.of(2026, 5, 4), "Invented Buyer",
                "batch-1", "pond-1", 12.5, new BigDecimal("1500.00")));
    }

    @Test
    void theAmountIsTheRevenueToThePaisa() {
        String halfAPaisa = save("t1", 100.005);
        String noRevenue = save("t1", null);

        assertThat(sales.find("t1", halfAPaisa)).map(HarvestSale::amount).contains(new BigDecimal("100.01"));
        assertThat(sales.find("t1", noRevenue)).map(HarvestSale::amount).contains(new BigDecimal("0.00"));
    }

    @Test
    void leavesTheThreadWithoutACompany() {
        sales.of("t1");
        assertThat(TenantContext.getTenantId()).isNull();
        assertThat(TenantContext.getParentTenantId()).isNull();

        TenantContext.setTenantId("x");
        TenantContext.setParentTenantId("parent-of-x");
        sales.find("t1", "no-such-harvest");
        assertThat(TenantContext.getTenantId()).isEqualTo("x");
        assertThat(TenantContext.getParentTenantId()).isEqualTo("parent-of-x");
    }

    private String save(String tenantId, Double revenue) {
        return repository.save(HarvestLog.builder().tenantId(tenantId).revenue(revenue).build()).getId();
    }
}
