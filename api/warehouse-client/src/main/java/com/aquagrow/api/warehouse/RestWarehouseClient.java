package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.warehouse.contract.WarehouseCompany;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The {@link WarehouseClient} over REST, one method per warehouse endpoint. Every call is made with the application's own
 * service account (client credentials); calls for a company name it in headers.
 * <p>
 * A refusal (4xx) becomes a {@link WarehouseRefusalException} carrying the warehouse's message and status. No answer,
 * a 5xx or an answer that cannot be read becomes a {@link WarehouseUnavailableException}. Calls that are safe to
 * repeat are tried again after one. Tokens and secrets are never logged.
 */
public class RestWarehouseClient implements WarehouseClient {

    // Named after the interface, so that log lines and logging settings stay as they were
    private static final Logger log = LoggerFactory.getLogger(WarehouseClient.class);

    private static final ParameterizedTypeReference<List<WarehouseApi.Access>> ACCESSES =
            new ParameterizedTypeReference<>() {
            };
    private static final ParameterizedTypeReference<List<WarehouseApi.Availability>> AVAILABILITY =
            new ParameterizedTypeReference<>() {
            };
    private static final ParameterizedTypeReference<List<WarehouseApi.UsageRow>> USAGE =
            new ParameterizedTypeReference<>() {
            };
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WarehouseProperties properties;
    private final RestClient rest;

    private final Object loginLock = new Object();
    private String token;
    private Instant tokenExpiresAt = Instant.MIN;

    private final Supplier<WarehouseCompany> company;

    /** @param company the company of the current call; throws if there is none */
    public RestWarehouseClient(WarehouseProperties properties, RestClient.Builder builder,
                               Supplier<WarehouseCompany> company) {
        this.properties = properties;
        this.company = company;
        this.rest = builder.defaultStatusHandler(HttpStatusCode::isError, (request, response) -> refuse(response))
                .build();
    }

    // ---- For the company of the current call ----

    /** NOT_ENROLLED, REQUESTED, REJECTED, ENROLLED, ACTIVE or SUSPENDED. */
    @Override
    public String me() {
        return forCompany(true, WarehouseApi.Me.class,
                () -> rest.get().uri(url("/api/me"))).status();
    }

    /** Asks for the company to be enrolled; answers its status. Repeating it changes nothing. */
    @Override
    public String requestEnrolment(String name) {
        return forCompany(true, WarehouseApi.Me.class,
                () -> rest.post().uri(url("/api/enrolment"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new WarehouseApi.EnrolmentRequest(name))).status();
    }

    @Override
    public List<WarehouseApi.Availability> availability() {
        return forCompany(true, AVAILABILITY, () -> rest.get().uri(url("/api/availability")));
    }

    /**
     * Asks for access. The body is sent as given, byte for byte, so that a retry under the same key is the same
     * request to the warehouse.
     */
    @Override
    public WarehouseApi.Access requestAccess(String idempotencyKey, String jsonBody) {
        return forCompany(true, WarehouseApi.Access.class,
                () -> rest.post().uri(url("/api/access-requests"))
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(jsonBody.getBytes(StandardCharsets.UTF_8)));
    }

    /** Asks to extend or widen an approved access. */
    @Override
    public WarehouseApi.AccessChange changeAccess(String idempotencyKey, String accessId,
                                                  WarehouseApi.AccessChangeRequest request) {
        return forCompany(true, WarehouseApi.AccessChange.class,
                () -> rest.post().uri(url("/api/access-requests/{id}/changes"), accessId)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request));
    }

    /** Every request of the company, newest first. */
    @Override
    public List<WarehouseApi.Access> myAccesses() {
        return forCompany(true, ACCESSES, () -> rest.get().uri(url("/api/access-requests/mine")));
    }

    /** A new token, which replaces the last one. Never tried twice. */
    @Override
    public String collectToken(String accessId) {
        return forCompany(false, WarehouseApi.TokenResponse.class,
                () -> rest.post().uri(url("/api/access-requests/{id}/token"), accessId)).token();
    }

    /** The account closes its own access. Repeatable. */
    public WarehouseApi.Access closeAccess(String accessId) {
        return forCompany(true, WarehouseApi.Access.class,
                () -> rest.post().uri(url("/api/access-requests/{id}/close"), accessId));
    }

    public WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, WarehouseApi.DrawRequest request) {
        return draw(idempotencyKey, feedToken, (Object) request);
    }

    /**
     * Draws with a body stored earlier, sent as given, byte for byte, so that a resend under the same key is the
     * same request to the warehouse.
     */
    @Override
    public WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, String jsonBody) {
        return draw(idempotencyKey, feedToken, (Object) jsonBody.getBytes(StandardCharsets.UTF_8));
    }

    private WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, Object body) {
        return forCompany(true, WarehouseApi.DrawResult.class,
                () -> rest.post().uri(url("/api/draws"))
                        .header("Idempotency-Key", idempotencyKey)
                        .header("X-Feed-Token", feedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body));
    }

    /** Gives feed back from an issue. Needs no token. */
    @Override
    public WarehouseApi.ReturnResult returnFeed(String idempotencyKey, String issueId, BigDecimal kg) {
        return forCompany(true, WarehouseApi.ReturnResult.class,
                () -> rest.post().uri(url("/api/draws/{issueId}/returns"), issueId)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new WarehouseApi.ReturnRequest(kg)));
    }

    /** The company's own monthly usage. Every argument is optional. */
    public List<WarehouseApi.UsageRow> usage(YearMonth from, YearMonth to, String feedType) {
        return forCompany(true, USAGE, () -> rest.get().uri(UriComponentsBuilder
                .fromUriString(url("/api/usage/mine"))
                .queryParamIfPresent("from", java.util.Optional.ofNullable(from))
                .queryParamIfPresent("to", java.util.Optional.ofNullable(to))
                .queryParamIfPresent("feedType", java.util.Optional.ofNullable(feedType))
                .encode().build().toUri()));
    }

    // ---- With no user: undoing, returning and closing, for the company named in the request ----

    /** Undoes the draw the company made, or would make, with this key. Repeatable. */
    @Override
    public WarehouseApi.DrawResult systemCancelDraw(String companyId, String idempotencyKey) {
        return send(true, () -> rest.post().uri(url("/api/system/draws/cancel"))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.CancelDrawRequest(companyId, idempotencyKey)),
                response -> response.body(WarehouseApi.DrawResult.class));
    }

    /** As the company's own return, under the same key. */
    @Override
    public WarehouseApi.ReturnResult systemReturn(String idempotencyKey, String companyId, String issueId,
                                                  BigDecimal kg) {
        return send(true, () -> rest.post().uri(url("/api/system/draws/{issueId}/returns"), issueId)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.SystemReturnRequest(companyId, kg)),
                response -> response.body(WarehouseApi.ReturnResult.class));
    }

    /** Closes a company's access when its batch has finished. Repeatable. */
    @Override
    public WarehouseApi.Access systemCloseAccess(String companyId, String accessId) {
        return send(true, () -> rest.post().uri(url("/api/system/access/{id}/close"), accessId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.SystemCloseRequest(companyId)),
                response -> response.body(WarehouseApi.Access.class));
    }

    // ---- Plumbing ----

    private <T> T forCompany(boolean repeatable, Class<T> type, Supplier<RestClient.RequestHeadersSpec<?>> request) {
        return send(repeatable, naming(company.get(), request), response -> response.body(type));
    }

    private <T> T forCompany(boolean repeatable, ParameterizedTypeReference<T> type,
                             Supplier<RestClient.RequestHeadersSpec<?>> request) {
        return send(repeatable, naming(company.get(), request), response -> response.body(type));
    }

    private static Supplier<RestClient.RequestHeadersSpec<?>> naming(WarehouseCompany company,
                                                                     Supplier<RestClient.RequestHeadersSpec<?>> request) {
        return () -> {
            RestClient.RequestHeadersSpec<?> spec = request.get()
                    .header("X-Company-Id", company.companyId())
                    .header("X-Account-Id", company.accountId());
            if (hasText(company.companyName())) {
                // Headers are ASCII; the warehouse decodes this
                spec = spec.header("X-Company-Name",
                        URLEncoder.encode(company.companyName(), StandardCharsets.UTF_8).replace("+", "%20"));
            }
            if (hasText(company.userId())) {
                spec = spec.header("X-User-Id", company.userId());
            }
            return spec;
        };
    }

    /**
     * Sends with the service account's token. A repeatable request that got no answer, a 5xx or a refused token is
     * sent again, up to {@code warehouse.max-attempts}.
     */
    private <T> T send(boolean repeatable, Supplier<RestClient.RequestHeadersSpec<?>> request,
                       Function<RestClient.ResponseSpec, T> read) {
        int attempts = repeatable ? Math.max(1, properties.getMaxAttempts()) : 1;
        for (int attempt = 1; ; attempt++) {
            try {
                return call(() -> read.apply(request.get()
                        .header(HttpHeaders.AUTHORIZATION, serviceBearer())
                        .retrieve()
                        .onStatus(status -> status.value() == 401, this::dropToken)));
            } catch (WarehouseUnavailableException unavailable) {
                if (attempt >= attempts) {
                    throw unavailable;
                }
                log.info("Asking the feed warehouse again after no usable answer");
                pause();
            }
        }
    }

    private void pause() {
        try {
            Thread.sleep(properties.getRetryBackoff());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WarehouseUnavailableException(e);
        }
    }

    private static boolean hasText(String value) {
        return StringUtils.hasText(value);
    }

    private String url(String path) {
        if (!properties.isConfigured()) {
            throw new BusinessException("The feed warehouse is not in use");
        }
        return properties.baseUrl() + path;
    }

    private static <T> T call(Supplier<T> request) {
        T answer;
        try {
            answer = request.get();
        } catch (BusinessException e) {
            throw e;
        } catch (RestClientException e) {
            log.warn("The feed warehouse did not answer: {}", e.getMessage());
            throw new WarehouseUnavailableException(e);
        }
        if (answer == null) {
            throw new WarehouseUnavailableException();
        }
        return answer;
    }

    private static void refuse(ClientHttpResponse response) throws IOException {
        HttpStatusCode status = response.getStatusCode();
        if (!status.is4xxClientError()) {
            log.warn("The feed warehouse failed with {}", status.value());
            throw new WarehouseUnavailableException();
        }
        String message = messageOf(StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8));
        throw new WarehouseRefusalException(status.value(), message != null ? message
                : "The feed warehouse refused the request (" + status.value() + ")");
    }

    private static String messageOf(String body) {
        if (!StringUtils.hasText(body)) {
            return null;
        }
        try {
            JsonNode message = JSON.readTree(body).get("message");
            return message != null && message.isString() && StringUtils.hasText(message.asString())
                    ? message.asString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The service account's token, fetched with client credentials and reused until shortly before it runs out. */
    private String serviceBearer() {
        synchronized (loginLock) {
            if (token == null || !Instant.now().isBefore(tokenExpiresAt)) {
                WarehouseProperties.SystemLogin login = properties.getSystem();
                if (!login.isConfigured()) {
                    log.warn("The warehouse login (warehouse.system.*) is not configured");
                    throw new WarehouseUnavailableException();
                }
                MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("grant_type", "client_credentials");
                form.add("client_id", login.getClientId());
                form.add("client_secret", login.getClientSecret());
                TokenGrant grant = call(() -> rest.post().uri(login.getTokenUri())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(form)
                        .retrieve()
                        .onStatus(HttpStatusCode::isError, (request, response) -> {
                            log.warn("Sign-in for the feed warehouse failed: {}", response.getStatusCode().value());
                            throw new WarehouseUnavailableException();
                        })
                        .body(TokenGrant.class));
                if (!StringUtils.hasText(grant.accessToken())) {
                    throw new WarehouseUnavailableException();
                }
                token = grant.accessToken();
                tokenExpiresAt = Instant.now().plusSeconds(grant.expiresIn()).minus(properties.getTokenRefreshMargin());
            }
            return "Bearer " + token;
        }
    }

    /** The warehouse no longer accepts the token: forget it, so that the next attempt signs in again. */
    private void dropToken(org.springframework.http.HttpRequest request, ClientHttpResponse response) {
        synchronized (loginLock) {
            token = null;
            tokenExpiresAt = Instant.MIN;
        }
        log.warn("The feed warehouse refused the token; signing in again");
        throw new WarehouseUnavailableException();
    }

    record TokenGrant(@JsonProperty("access_token") String accessToken, @JsonProperty("expires_in") long expiresIn) {

        @Override
        public String toString() {
            return "TokenGrant[accessToken=***, expiresIn=" + expiresIn + "]";
        }
    }
}
