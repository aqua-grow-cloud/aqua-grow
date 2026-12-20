package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.function.Supplier;

/**
 * The api's calls to the feed warehouse, one method per warehouse endpoint. Company calls forward the signed-in
 * user's bearer token; {@code system} calls use the api's own client-credentials login and name the company.
 * <p>
 * A refusal (4xx) becomes a {@link WarehouseRefusalException} carrying the warehouse's message and status. No answer, a 5xx or an
 * answer that cannot be read becomes a {@link WarehouseUnavailableException}. Tokens are never logged.
 */
@Slf4j
public class WarehouseClient {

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
    private static final Duration TOKEN_MARGIN = Duration.ofSeconds(30);
    private static final java.util.function.Predicate<HttpStatusCode> UNAUTHORIZED = status -> status.value() == 401;

    private final WarehouseProperties properties;
    private final RestClient rest;

    private final Object systemLoginLock = new Object();
    private String systemToken;
    private Instant systemTokenExpiresAt = Instant.MIN;

    public WarehouseClient(WarehouseProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        this.rest = builder.defaultStatusHandler(HttpStatusCode::isError, (request, response) -> refuse(response))
                .build();
    }

    // ---- The signed-in user's company ----

    /** NOT_ENROLLED, REQUESTED, REJECTED, ENROLLED, ACTIVE or SUSPENDED. */
    public String me() {
        String bearer = userBearer();
        return call(() -> rest.get().uri(url("/api/me"))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve().body(WarehouseApi.Me.class)).status();
    }

    /** Asks for the user's company to be enrolled; answers its status. Repeating it changes nothing. */
    public String requestEnrolment(String name) {
        String bearer = userBearer();
        return call(() -> rest.post().uri(url("/api/enrolment"))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.EnrolmentRequest(name))
                .retrieve().body(WarehouseApi.Me.class)).status();
    }

    public List<WarehouseApi.Availability> availability() {
        String bearer = userBearer();
        return call(() -> rest.get().uri(url("/api/availability"))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve().body(AVAILABILITY));
    }

    /**
     * Asks for access. The body is sent as given, byte for byte, so that a retry under the same key is the same
     * request to the warehouse.
     */
    public WarehouseApi.Access requestAccess(String idempotencyKey, String jsonBody) {
        String bearer = userBearer();
        return call(() -> rest.post().uri(url("/api/access-requests"))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(jsonBody.getBytes(StandardCharsets.UTF_8))
                .retrieve().body(WarehouseApi.Access.class));
    }

    /** Every request of the company, newest first. */
    public List<WarehouseApi.Access> myAccesses() {
        String bearer = userBearer();
        return call(() -> rest.get().uri(url("/api/access-requests/mine"))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve().body(ACCESSES));
    }

    /** A new token, which replaces the last one. */
    public String collectToken(String accessId) {
        String bearer = userBearer();
        return call(() -> rest.post().uri(url("/api/access-requests/{id}/token"), accessId)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve().body(WarehouseApi.TokenResponse.class)).token();
    }

    /** The account closes its own access. Repeatable. */
    public WarehouseApi.Access closeAccess(String accessId) {
        String bearer = userBearer();
        return call(() -> rest.post().uri(url("/api/access-requests/{id}/close"), accessId)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve().body(WarehouseApi.Access.class));
    }

    public WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, WarehouseApi.DrawRequest request) {
        String bearer = userBearer();
        return call(() -> rest.post().uri(url("/api/draws"))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", idempotencyKey)
                .header("X-Feed-Token", feedToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve().body(WarehouseApi.DrawResult.class));
    }

    /**
     * Draws with a body stored earlier, sent as given, byte for byte, so that a resend under the same key is the
     * same request to the warehouse.
     */
    public WarehouseApi.DrawResult draw(String idempotencyKey, String feedToken, String jsonBody) {
        String bearer = userBearer();
        return call(() -> rest.post().uri(url("/api/draws"))
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", idempotencyKey)
                .header("X-Feed-Token", feedToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(jsonBody.getBytes(StandardCharsets.UTF_8))
                .retrieve().body(WarehouseApi.DrawResult.class));
    }

    /** Gives feed back from an issue. Needs no token. */
    public WarehouseApi.ReturnResult returnFeed(String idempotencyKey, String issueId, BigDecimal kg) {
        String bearer = userBearer();
        return call(() -> rest.post().uri(url("/api/draws/{issueId}/returns"), issueId)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.ReturnRequest(kg))
                .retrieve().body(WarehouseApi.ReturnResult.class));
    }

    /** The company's own monthly usage. Every argument is optional. */
    public List<WarehouseApi.UsageRow> usage(YearMonth from, YearMonth to, String feedType) {
        String bearer = userBearer();
        java.net.URI uri = UriComponentsBuilder.fromUriString(url("/api/usage/mine"))
                .queryParamIfPresent("from", java.util.Optional.ofNullable(from))
                .queryParamIfPresent("to", java.util.Optional.ofNullable(to))
                .queryParamIfPresent("feedType", java.util.Optional.ofNullable(feedType))
                .encode().build().toUri();
        return call(() -> rest.get().uri(uri)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve().body(USAGE));
    }

    // ---- The api's own login: only undoing, returning and closing ----

    /** Undoes the draw the company made, or would make, with this key. Repeatable. */
    public WarehouseApi.DrawResult systemCancelDraw(String companyId, String idempotencyKey) {
        return call(() -> rest.post().uri(url("/api/system/draws/cancel"))
                .header(HttpHeaders.AUTHORIZATION, systemBearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.CancelDrawRequest(companyId, idempotencyKey))
                .retrieve().onStatus(UNAUTHORIZED, this::dropSystemToken).body(WarehouseApi.DrawResult.class));
    }

    /** As the company's own return, under the same key. */
    public WarehouseApi.ReturnResult systemReturn(String idempotencyKey, String companyId, String issueId,
                                                  BigDecimal kg) {
        return call(() -> rest.post().uri(url("/api/system/draws/{issueId}/returns"), issueId)
                .header(HttpHeaders.AUTHORIZATION, systemBearer())
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.SystemReturnRequest(companyId, kg))
                .retrieve().onStatus(UNAUTHORIZED, this::dropSystemToken).body(WarehouseApi.ReturnResult.class));
    }

    /** Closes a company's access when its batch has finished. Repeatable. */
    public WarehouseApi.Access systemCloseAccess(String companyId, String accessId) {
        return call(() -> rest.post().uri(url("/api/system/access/{id}/close"), accessId)
                .header(HttpHeaders.AUTHORIZATION, systemBearer())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new WarehouseApi.SystemCloseRequest(companyId))
                .retrieve().onStatus(UNAUTHORIZED, this::dropSystemToken).body(WarehouseApi.Access.class));
    }

    // ---- Plumbing ----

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

    private static String userBearer() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            return "Bearer " + jwt.getTokenValue();
        }
        throw new BusinessException("Sign in to use the feed warehouse");
    }

    /** The api's own token, fetched with client credentials and reused until shortly before it runs out. */
    private String systemBearer() {
        synchronized (systemLoginLock) {
            if (systemToken == null || !Instant.now().isBefore(systemTokenExpiresAt)) {
                WarehouseProperties.SystemLogin login = properties.getSystem();
                if (!login.isConfigured()) {
                    log.warn("The api's warehouse login (warehouse.system.*) is not configured");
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
                            log.warn("The api could not sign in to the feed warehouse: {}",
                                    response.getStatusCode().value());
                            throw new WarehouseUnavailableException();
                        })
                        .body(TokenGrant.class));
                if (!StringUtils.hasText(grant.accessToken())) {
                    throw new WarehouseUnavailableException();
                }
                systemToken = grant.accessToken();
                systemTokenExpiresAt = Instant.now().plusSeconds(grant.expiresIn()).minus(TOKEN_MARGIN);
            }
            return "Bearer " + systemToken;
        }
    }

    /** The warehouse no longer accepts the api's token: forget it, so that the next call signs in again. */
    private void dropSystemToken(org.springframework.http.HttpRequest request, ClientHttpResponse response) {
        synchronized (systemLoginLock) {
            systemToken = null;
            systemTokenExpiresAt = Instant.MIN;
        }
        log.warn("The feed warehouse refused the api's own login; it will sign in again");
        throw new WarehouseUnavailableException();
    }

    record TokenGrant(@JsonProperty("access_token") String accessToken, @JsonProperty("expires_in") long expiresIn) {

        @Override
        public String toString() {
            return "TokenGrant[accessToken=***, expiresIn=" + expiresIn + "]";
        }
    }
}
