package com.aquagrow.api.warehouse;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Where the feed warehouse is and how the api signs in to it. Nothing here is required: without a {@link #url} or
 * {@link #direct} the api never calls the warehouse and every company keeps its own feed stock.
 */
@ConfigurationProperties("warehouse")
public class WarehouseProperties {

    /** The base URL, such as {@code http://warehouse:8092}. Blank and not {@link #direct}: no warehouse is in use. */
    private String url;

    /** Whether to call a warehouse that runs in this process, without REST. The URL and the login are then not used. */
    private boolean direct;

    /** How long an account's warehouse status is trusted before it is asked again. */
    private Duration statusCacheTtl = Duration.ofSeconds(60);

    private Duration connectTimeout = Duration.ofSeconds(3);

    private Duration readTimeout = Duration.ofSeconds(10);

    /** How long before a token runs out that a new one is fetched. */
    private Duration tokenRefreshMargin = Duration.ofSeconds(30);

    /** Tries of a request that is safe to repeat, the first one included. */
    private int maxAttempts = 2;

    private Duration retryBackoff = Duration.ofMillis(200);

    /** The service account every warehouse call is made with. */
    private SystemLogin system = new SystemLogin();

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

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

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    public Duration getTokenRefreshMargin() {
        return tokenRefreshMargin;
    }

    public void setTokenRefreshMargin(Duration tokenRefreshMargin) {
        this.tokenRefreshMargin = tokenRefreshMargin;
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

    public SystemLogin getSystem() {
        return system;
    }

    public void setSystem(SystemLogin system) {
        this.system = system;
    }

    public boolean isConfigured() {
        return direct || StringUtils.hasText(url);
    }

    /** The URL without a trailing slash. */
    public String baseUrl() {
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    /** A Keycloak client with the {@code wh_*} roles, signed in with client credentials. */
    public static class SystemLogin {

        private String tokenUri;

        private String clientId;

        private String clientSecret;

        public String getTokenUri() {
            return tokenUri;
        }

        public void setTokenUri(String tokenUri) {
            this.tokenUri = tokenUri;
        }

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getClientSecret() {
            return clientSecret;
        }

        public void setClientSecret(String clientSecret) {
            this.clientSecret = clientSecret;
        }

        public boolean isConfigured() {
            return StringUtils.hasText(tokenUri) && StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
        }
    }
}
