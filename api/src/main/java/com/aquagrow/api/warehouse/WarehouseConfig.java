package com.aquagrow.api.warehouse;

import com.aquagrow.warehouse.contract.FeedWarehouse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The warehouse client, and scheduling for {@link FeedAccessCloseJob}. Without
 * {@code warehouse.direct} the client is never called and the job returns at once.
 */
@Slf4j
@Configuration
@EnableScheduling
@EnableConfigurationProperties(WarehouseProperties.class)
public class WarehouseConfig {

    /** @param warehouse the one in this process, handed over by {@code ModuleLauncher}, if it runs here */
    @Bean
    public WarehouseClient warehouseClient(WarehouseProperties properties, ObjectProvider<FeedWarehouse> warehouse) {
        if (properties.isDirect()) {
            return new DirectWarehouseClient(warehouse.getIfAvailable(() -> {
                throw new IllegalStateException("WAREHOUSE_DIRECT is on, but the warehouse does not run in this "
                        + "process. Add warehouse to AQUAGROW_MODULES. Turning WAREHOUSE_DIRECT off instead puts "
                        + "every company on its own feed stock.");
            }), properties, SignedInWarehouseCompany::current);
        }
        if (warehouse.getIfAvailable() != null) {
            log.warn("The warehouse runs in this process, but WAREHOUSE_DIRECT is off: every company feeds from its "
                    + "own stock");
        }
        return new NoWarehouseClient();
    }
}
