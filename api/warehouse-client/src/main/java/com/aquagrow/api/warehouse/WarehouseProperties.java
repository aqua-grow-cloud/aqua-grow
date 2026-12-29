package com.aquagrow.api.warehouse;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Whether and how the api calls the feed warehouse. Nothing here is required: without {@link #direct} the api never
 * calls the warehouse and every company keeps its own feed stock.
 */
@ConfigurationProperties("warehouse")
public class WarehouseProperties {

    /** Whether to call the warehouse, which then has to run in this process. Off: no warehouse is in use. */
    private boolean direct;

    /** How long an account's warehouse status is trusted before it is asked again. */
    private Duration statusCacheTtl = Duration.ofSeconds(60);

    private Duration readTimeout = Duration.ofSeconds(10);

    /** Tries of a request that is safe to repeat, the first one included. */
    private int maxAttempts = 2;

    private Duration retryBackoff = Duration.ofMillis(200);

    public boolean isDirect() {
        return direct;
    }

    public void setDirect(boolean direct) {
        this.direct = direct;
    }

    public Duration getStatusCacheTtl() {
        return statusCacheTtl;
    }

    public void setStatusCacheTtl(Duration statusCacheTtl) {
        this.statusCacheTtl = statusCacheTtl;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Duration getRetryBackoff() {
        return retryBackoff;
    }

    public void setRetryBackoff(Duration retryBackoff) {
        this.retryBackoff = retryBackoff;
    }

    public boolean isConfigured() {
        return direct;
    }
}
