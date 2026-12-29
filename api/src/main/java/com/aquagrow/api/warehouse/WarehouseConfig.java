package com.aquagrow.api.warehouse;

import com.aquagrow.warehouse.contract.FeedWarehouse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * The warehouse client, and scheduling for {@link FeedAccessCloseJob}. With neither {@code warehouse.url} nor
 * {@code warehouse.direct} the client is never called and the job returns at once.
 */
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
                        + "process. Add warehouse to AQUAGROW_MODULES, or turn WAREHOUSE_DIRECT off.");
            }), properties, SignedInWarehouseCompany::current);
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(properties.getConnectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(properties.getReadTimeout());
        return new RestWarehouseClient(properties, RestClient.builder().requestFactory(requestFactory),
                SignedInWarehouseCompany::current);
    }
}
