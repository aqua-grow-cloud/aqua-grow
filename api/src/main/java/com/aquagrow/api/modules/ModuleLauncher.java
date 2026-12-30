package com.aquagrow.api.modules;

import com.aquagrow.finance.contract.HarvestPayments;
import com.aquagrow.finance.contract.HarvestSales;
import com.aquagrow.finance.contract.HarvestSalesReceiver;
import com.aquagrow.warehouse.contract.FeedWarehouse;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Starts other backend services inside the api's process. Each stays a Spring application of its own, with its own port,
 * security, database user and connection pool.
 */
public final class ModuleLauncher {

    /** By name: the api does not compile against its modules. */
    private static final Map<String, String> APPLICATIONS = Map.of(
            "finance", "com.aquagrow.finance.FinanceApplication",
            "warehouse", "com.aquagrow.warehouse.WarehouseApplication");

    private ModuleLauncher() {
    }

    /**
     * Starts the modules in the order given.
     *
     * @param modules names separated by commas; null or blank starts none
     * @throws IllegalArgumentException if a name is unknown, before any module starts
     */
    public static List<ConfigurableApplicationContext> start(String modules) {
        if (modules == null || modules.isBlank()) {
            return List.of();
        }
        List<String> names = Arrays.stream(modules.split(",")).map(String::trim).toList();
        for (String name : names) {
            if (!APPLICATIONS.containsKey(name)) {
                throw new IllegalArgumentException("Unknown module '" + name + "' in '" + modules + "'");
            }
        }

        List<ConfigurableApplicationContext> started = new CopyOnWriteArrayList<>();
        for (String name : names) {
            started.add(run(name));
            if (started.size() == 1) {
                // Runs once the api has closed. Not added earlier: the last handler added runs first, and the first
                // application to start adds the one that ends logging
                SpringApplication.getShutdownHandlers()
                        .add(() -> started.reversed().forEach(ConfigurableApplicationContext::close));
            }
        }
        return List.copyOf(started);
    }

    /**
     * Gives farm the warehouse's {@link FeedWarehouse}, as the bean {@code feedWarehouse}, and finance's
     * {@link HarvestPayments}, as the bean {@code harvestPayments}, before farm creates its own beans. A module that
     * is not among them hands over nothing.
     */
    public static void handOver(List<ConfigurableApplicationContext> modules, SpringApplication farm) {
        for (ConfigurableApplicationContext module : modules) {
            handOver(module, FeedWarehouse.class, "feedWarehouse", farm);
            handOver(module, HarvestPayments.class, "harvestPayments", farm);
        }
    }

    private static <T> void handOver(ConfigurableApplicationContext module, Class<T> type, String name,
                                     SpringApplication farm) {
        T bean = module.getBeanProvider(type).getIfAvailable();
        if (bean != null) {
            farm.addInitializers(context -> context.getBeanFactory().registerSingleton(name, bean));
        }
    }

    /** Gives finance the farm's {@link HarvestSales}, once farm is up. Does nothing if finance is not among the modules. */
    public static void connect(List<ConfigurableApplicationContext> modules, ConfigurableApplicationContext farm) {
        HarvestSales sales = farm.getBeanProvider(HarvestSales.class).getIfAvailable();
        if (sales == null) {
            return;
        }
        for (ConfigurableApplicationContext module : modules) {
            module.getBeanProvider(HarvestSalesReceiver.class).ifAvailable(finance -> finance.connect(sales));
        }
    }

    private static ConfigurableApplicationContext run(String name) {
        Class<?> applicationClass = applicationClass(name);
        SpringApplication application = new SpringApplication(applicationClass);
        // Otherwise the log calls every module by the name of the class with the main method, the api's
        application.setMainApplicationClass(applicationClass);
        // Reads FINANCE_SPRING_..., never the api's SPRING_...
        application.setEnvironmentPrefix(name);
        // Spring's own hook would close the modules before the api, which still finishes its requests
        application.setRegisterShutdownHook(false);
        // An argument, because it has to win over the api's SPRING_CONFIG_LOCATION
        return application.run("--spring.config.location=classpath:/" + name + "/");
    }

    private static Class<?> applicationClass(String name) {
        try {
            return Class.forName(APPLICATIONS.get(name));
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Module '" + name + "' is not on the classpath", e);
        }
    }
}
