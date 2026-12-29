package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.util.List;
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
        farm.run(WarehouseConfigTest::assertNoWarehouseIsInUse);
        farmWithWarehouse.run(WarehouseConfigTest::assertNoWarehouseIsInUse);
        assertThat(warehouse.calls).isEmpty();
    }

    @Test
    void directCanBeOffWithAndWithoutTheWarehouseModule() {
        farm.withPropertyValues("WAREHOUSE_DIRECT=false").run(WarehouseConfigTest::assertNoWarehouseIsInUse);
        farmWithWarehouse.withPropertyValues("WAREHOUSE_DIRECT=false")
                .run(WarehouseConfigTest::assertNoWarehouseIsInUse);
        assertThat(warehouse.calls).isEmpty();
    }

    @Test
    void aWarehouseThatRunsUnusedIsLogged() {
        StringWriter logged = new StringWriter();
        Appender appender = WriterAppender.createAppender(PatternLayout.createDefaultLayout(), null, logged, "test",
                false, true);
        appender.start();
        Logger logger = (Logger) LogManager.getLogger(WarehouseConfig.class);
        Level before = logger.getLevel();
        logger.addAppender(appender);
        logger.setLevel(Level.WARN);
        try {
            farm.run(context -> assertThat(logged.toString()).isEmpty());
            farmWithWarehouse.withPropertyValues("WAREHOUSE_DIRECT=true")
                    .run(context -> assertThat(logged.toString()).isEmpty());

            farmWithWarehouse.run(context -> assertThat(logged.toString())
                    .containsOnlyOnce("WAREHOUSE_DIRECT is off"));
        } finally {
            logger.setLevel(before);
            logger.removeAppender(appender);
            appender.stop();
        }
    }

    /** Farm starts, and a call that comes anyway fails instead of getting a made-up answer. */
    private static void assertNoWarehouseIsInUse(AssertableApplicationContext context) {
        assertThat(context).hasNotFailed();
        assertThat(context.getBean(WarehouseProperties.class).isConfigured()).isFalse();
        WarehouseClient client = context.getBean(WarehouseClient.class);
        assertThat(client).isNotInstanceOf(DirectWarehouseClient.class);
        List<ThrowingCallable> calls = List.of(client::me, () -> client.requestEnrolment("Company"),
                client::availability, () -> client.requestAccess("k", "{}"),
                () -> client.changeAccess("k", "a1", null), client::myAccesses, () -> client.collectToken("a1"),
                () -> client.draw("k", "t", "{}"), () -> client.returnFeed("k", "i1", BigDecimal.ONE),
                () -> client.systemCancelDraw("c1", "k"),
                () -> client.systemReturn("k", "c1", "i1", BigDecimal.ONE),
                () -> client.systemCloseAccess("c1", "a1"));
        assertThat(calls).hasSameSizeAs(WarehouseClient.class.getMethods()).allSatisfy(call ->
                assertThatThrownBy(call).isExactlyInstanceOf(BusinessException.class)
                        .hasMessage("The feed warehouse is not in use"));
    }

    @Test
    void directNeedsTheWarehouseModule() {
        farm.withPropertyValues("WAREHOUSE_DIRECT=true").run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("AQUAGROW_MODULES"));
    }

    @Test
    void directCallsTheWarehouseOfThisProcess() {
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
