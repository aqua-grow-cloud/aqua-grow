package com.aquagrow.api.warehouse;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Where the feed warehouse is and how the api signs in to it. Nothing here is required: without a {@link #url} the
 * api never calls the warehouse and every company keeps its own feed stock.
 */
@Data
@ConfigurationProperties("warehouse")
public class WarehouseProperties {

    /** The warehouse's base URL, such as {@code http://warehouse:8092}. Blank: the warehouse is not in use. */
    private String url;

    /** How long an account's warehouse status is trusted before it is asked again. */
    private Duration statusCacheTtl = Duration.ofSeconds(60);

    private Duration connectTimeout = Duration.ofSeconds(3);

    private Duration readTimeout = Duration.ofSeconds(10);

    /** The api's own login, for what it does with no user signed in: undo a draw, finish a return, close access. */
    private SystemLogin system = new SystemLogin();

    public boolean isConfigured() {
        return StringUtils.hasText(url);
    }

    /** The URL without a trailing slash. */
    public String baseUrl() {
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    /** A Keycloak client with the {@code warehouse-system} role, signed in with client credentials. */
    @Data
    public static class SystemLogin {

        private String tokenUri;

        private String clientId;

        @ToString.Exclude
        private String clientSecret;

        public boolean isConfigured() {
            return StringUtils.hasText(tokenUri) && StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
        }
    }
}
