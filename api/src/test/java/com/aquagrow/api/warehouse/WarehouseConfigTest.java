package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.WarehouseUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** With the api's own application.properties, so that the variables' names are tested too. */
class WarehouseConfigTest {

    private final FakeFeedWarehouse warehouse = new FakeFeedWarehouse();
    private final ApplicationContextRunner farm = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(WarehouseConfig.class);
    private final ApplicationContextRunner farmWithWarehouse = farm.withInitializer(
            context -> context.getBeanFactory().registerSingleton("feedWarehouse", warehouse));

    @Test
    void directIsOffByDefault() {
        farm.run(context -> assertThat(context).getBean(WarehouseClient.class)
                .isInstanceOf(RestWarehouseClient.class));
        farmWithWarehouse.run(context -> {
            assertThat(context).getBean(WarehouseClient.class).isInstanceOf(RestWarehouseClient.class);
            assertThat(context.getBean(WarehouseProperties.class).isConfigured()).isFalse();
        });
    }

    @Test
    void directNeedsTheWarehouseModule() {
        farm.withPropertyValues("WAREHOUSE_DIRECT=true").run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("AQUAGROW_MODULES"));
    }

    @Test
    void directNeedsNoUrlAndNoServiceAccount() {
        warehouse.answer = call -> null;

        farmWithWarehouse.withPropertyValues("WAREHOUSE_DIRECT=true").run(context -> {
            assertThat(context).getBean(WarehouseClient.class).isInstanceOf(DirectWarehouseClient.class);
            assertThatThrownBy(() -> context.getBean(WarehouseClient.class).systemCloseAccess("c1", "a1"))
                    .isInstanceOf(WarehouseUnavailableException.class);
        });

        assertThat(warehouse.calls).isNotEmpty();
    }

    @Test
    void directCountsAsConfigured() {
        WarehouseProperties properties = new WarehouseProperties();
        assertThat(properties.isConfigured()).isFalse();

        properties.setDirect(true);

        assertThat(properties.isConfigured()).isTrue();
    }

    @Test
    void theClientIsClosedWithFarm() {
        AtomicReference<WarehouseClient> client = new AtomicReference<>();
        farmWithWarehouse.withPropertyValues("WAREHOUSE_DIRECT=true")
                .run(context -> client.set(context.getBean(WarehouseClient.class)));

        assertThatThrownBy(() -> client.get().systemCloseAccess("c1", "a1"))
                .isInstanceOf(WarehouseUnavailableException.class);
        assertThat(warehouse.calls).isEmpty();
    }
}
