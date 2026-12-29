package com.aquagrow.api.warehouse;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * The warehouse client, and scheduling for {@link FeedAccessCloseJob}. With no {@code warehouse.url} the client is
 * never called and the job returns at once.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(WarehouseProperties.class)
public class WarehouseConfig {

    @Bean
    public WarehouseClient warehouseClient(WarehouseProperties properties) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(properties.getConnectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(properties.getReadTimeout());
        return new RestWarehouseClient(properties, RestClient.builder().requestFactory(requestFactory),
                SignedInWarehouseCompany::current);
    }
}
