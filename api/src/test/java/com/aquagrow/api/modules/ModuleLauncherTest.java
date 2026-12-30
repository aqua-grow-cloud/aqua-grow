package com.aquagrow.api.modules;

import com.aquagrow.api.warehouse.FakeFeedWarehouse;
import com.aquagrow.finance.contract.HarvestPayments;
import com.aquagrow.finance.contract.HarvestSales;
import com.aquagrow.finance.contract.HarvestSalesReceiver;
import com.aquagrow.warehouse.contract.FeedWarehouse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ModuleLauncherTest {

    @Test
    void startsNothingWhenNoModuleIsNamed() {
        assertThat(ModuleLauncher.start(null)).isEmpty();
        assertThat(ModuleLauncher.start(" ")).isEmpty();
    }

    @Test
    void refusesAnUnknownModule() {
        assertThatThrownBy(() -> ModuleLauncher.start("finance,payroll"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("payroll");
    }

    @Test
    void farmGetsTheWarehouseOfItsModule() {
        FeedWarehouse warehouse = new FakeFeedWarehouse();
        try (ConfigurableApplicationContext finance = module(null);
                ConfigurableApplicationContext module = module(warehouse);
                ConfigurableApplicationContext farm = farmWith(List.of(finance, module))) {
            assertThat(farm.getBean("feedWarehouse")).isSameAs(warehouse);
        }
    }

    @Test
    void withoutAWarehouseModuleNothingIsHandedOver() {
        try (ConfigurableApplicationContext finance = module(null);
                ConfigurableApplicationContext farm = farmWith(List.of(finance))) {
            assertThat(farm.getBeanProvider(FeedWarehouse.class).getIfAvailable()).isNull();
        }
    }

    @Test
    void farmGetsFinancesHarvestPayments() {
        HarvestPayments payments = mock(HarvestPayments.class);
        try (ConfigurableApplicationContext warehouse = module(null);
                AnnotationConfigApplicationContext finance = new AnnotationConfigApplicationContext()) {
            finance.registerBean("standingHarvestPayments", HarvestPayments.class, () -> payments);
            finance.refresh();

            try (ConfigurableApplicationContext farm = farmWith(List.of(warehouse, finance))) {
                assertThat(farm.getBean("harvestPayments")).isSameAs(payments);
            }
        }
    }

    @Test
    void withoutAFinanceModuleFarmGetsNoHarvestPayments() {
        try (ConfigurableApplicationContext warehouse = module(null);
                ConfigurableApplicationContext farm = farmWith(List.of(warehouse))) {
            assertThat(farm.getBeanProvider(HarvestPayments.class).getIfAvailable()).isNull();
        }
    }

    @Test
    void financeGetsTheFarmsHarvests() {
        HarvestSales sales = mock(HarvestSales.class);
        List<HarvestSales> received = new ArrayList<>();
        try (ConfigurableApplicationContext warehouse = module(null);
                AnnotationConfigApplicationContext finance = new AnnotationConfigApplicationContext();
                AnnotationConfigApplicationContext farm = new AnnotationConfigApplicationContext()) {
            finance.registerBean(HarvestSalesReceiver.class, () -> received::add);
            finance.refresh();
            farm.registerBean(HarvestSales.class, () -> sales);
            farm.refresh();

            ModuleLauncher.connect(List.of(warehouse, finance), farm);

            assertThat(received).containsExactly(sales);
        }
    }

    /** @param warehouse its bean, under the name it has in the warehouse, or null for none */
    private static ConfigurableApplicationContext module(FeedWarehouse warehouse) {
        AnnotationConfigApplicationContext module = new AnnotationConfigApplicationContext();
        if (warehouse != null) {
            module.registerBean("directFeedWarehouse", FeedWarehouse.class, () -> warehouse);
        }
        module.refresh();
        return module;
    }

    private static ConfigurableApplicationContext farmWith(List<ConfigurableApplicationContext> modules) {
        SpringApplication farm = new SpringApplication(Farm.class);
        farm.setWebApplicationType(WebApplicationType.NONE);
        farm.setRegisterShutdownHook(false);
        ModuleLauncher.handOver(modules, farm);
        return farm.run();
    }

    @Configuration
    static class Farm {
    }
}
