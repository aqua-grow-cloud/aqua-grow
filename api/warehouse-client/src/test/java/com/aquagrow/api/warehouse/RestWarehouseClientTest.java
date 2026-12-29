package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.warehouse.contract.WarehouseCompany;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RestWarehouseClientTest {

    private static final String BASE = "http://warehouse.test";
    private static final String TOKEN_URI = "http://sso.test/token";

    private MockRestServiceServer server;
    private RestWarehouseClient client;

    @BeforeEach
    void setUp() {
        WarehouseProperties properties = new WarehouseProperties();
        properties.setUrl(BASE + "/");
        properties.getSystem().setTokenUri(TOKEN_URI);
        properties.getSystem().setClientId("aqua-grow-api");
        properties.getSystem().setClientSecret("s3cret");
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        properties.setRetryBackoff(java.time.Duration.ZERO);
        company = new WarehouseCompany("c1", "b1", "Fïsh Farm + Co", "u1");
        client = new RestWarehouseClient(properties, builder, () -> {
            if (company == null) {
                throw new BusinessException("Sign in to use the feed warehouse");
            }
            return company;
        });
    }

    private WarehouseCompany company;

    /** The sign-in that any call starts with. */
    private void expectSignIn() {
        server.expect(once(), requestTo(TOKEN_URI)).andRespond(withSuccess(
                "{\"access_token\":\"service-jwt\",\"expires_in\":300}", MediaType.APPLICATION_JSON));
    }

    @Test
    void companyCallsUseTheServiceTokenAndNameTheCompany() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/me"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer service-jwt"))
                .andExpect(header("X-Company-Id", "c1"))
                .andExpect(header("X-Account-Id", "b1"))
                .andExpect(header("X-Company-Name", "F%C3%AFsh%20Farm%20%2B%20Co"))
                .andExpect(header("X-User-Id", "u1"))
                .andRespond(withSuccess("{\"status\":\"ACTIVE\"}", MediaType.APPLICATION_JSON));

        assertThat(client.me()).isEqualTo("ACTIVE");
        server.verify();
    }

    @Test
    void aRepeatableCallIsTriedAgainOnce() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/me")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(BASE + "/api/me"))
                .andRespond(withSuccess("{\"status\":\"ACTIVE\"}", MediaType.APPLICATION_JSON));

        assertThat(client.me()).isEqualTo("ACTIVE");
        server.verify();
    }

    @Test
    void collectingATokenIsNeverTriedTwice() {
        expectSignIn();
        server.expect(once(), requestTo(BASE + "/api/access-requests/a1/token"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.collectToken("a1")).isInstanceOf(WarehouseUnavailableException.class);
        server.verify();
    }

    @Test
    void anAccessRequestSendsItsKeyAndExactlyTheGivenBytes() {
        expectSignIn();
        String body = "{\"batchId\":\"b1\",\"batchName\":\"B 1\"}";
        server.expect(requestTo(BASE + "/api/access-requests"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "k-1"))
                .andExpect(content().string(body))
                .andRespond(withSuccess(accessJson("a1", "PENDING"), MediaType.APPLICATION_JSON));

        WarehouseApi.Access access = client.requestAccess("k-1", body);

        assertThat(access.id()).isEqualTo("a1");
        assertThat(access.status()).isEqualTo("PENDING");
        server.verify();
    }

    @Test
    void aChangeSendsItsKeyAndIsTriedAgainOnce() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/access-requests/a1/changes"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(BASE + "/api/access-requests/a1/changes"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "k-1"))
                .andExpect(content().json("{\"feedTypes\":[\"Grower\"],\"maxKgPerDay\":280,"
                        + "\"validTo\":\"2027-03-31\"}"))
                .andRespond(withSuccess("{\"id\":\"c1\",\"accessId\":\"a1\",\"companyName\":null,"
                        + "\"askedFeedTypes\":[\"Grower\"],\"askedMaxKgPerDay\":280,"
                        + "\"askedValidTo\":\"2027-03-31\",\"status\":\"PENDING\"}", MediaType.APPLICATION_JSON));

        WarehouseApi.AccessChange change = client.changeAccess("k-1", "a1", new WarehouseApi.AccessChangeRequest(
                List.of("Grower"), new BigDecimal("280"), LocalDate.of(2027, 3, 31)));

        assertThat(change.id()).isEqualTo("c1");
        assertThat(change.status()).isEqualTo("PENDING");
        assertThat(change.askedValidTo()).isEqualTo(LocalDate.of(2027, 3, 31));
        server.verify();
    }

    @Test
    void anAccessFromAnOlderWarehouseIsRead() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/access-requests/mine"))
                .andRespond(withSuccess("[" + accessJson("a1", "APPROVED") + "]", MediaType.APPLICATION_JSON));

        assertThat(client.myAccesses()).singleElement().satisfies(access -> {
            assertThat(access.lateEntryUntil()).isNull();
            assertThat(access.drawable()).isNull();
            assertThat(access.changeable()).isNull();
            assertThat(access.latestChange()).isNull();
        });
    }

    @Test
    void aRefusalBecomesABusinessExceptionWithTheWarehousesMessage() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/access-requests/a1/token"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"message\":\"This access is not approved yet\",\"type\":\"BUSINESS_ERROR\"}"));

        assertThatThrownBy(() -> client.collectToken("a1"))
                .isInstanceOfSatisfying(WarehouseRefusalException.class, refusal -> {
                    assertThat(refusal.getStatus()).isEqualTo(400);
                    assertThat(refusal.isDecision()).isTrue();
                })
                .hasMessage("This access is not approved yet");
    }

    @Test
    void onlyARejectedRequestIsADecision() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/me")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON).body("{\"message\":\"This clashes with another change\"}"));
        server.expect(requestTo(BASE + "/api/me")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(MediaType.APPLICATION_JSON).body("{\"message\":\"Used for another request\"}"));

        assertThatThrownBy(() -> client.me()).isInstanceOfSatisfying(WarehouseRefusalException.class,
                refusal -> assertThat(refusal.isDecision()).isFalse());
        assertThatThrownBy(() -> client.me()).isInstanceOfSatisfying(WarehouseRefusalException.class,
                refusal -> assertThat(refusal.isDecision()).isTrue());
    }

    @Test
    void anUnreachableWarehouseIsReportedAsUnavailable() {
        expectSignIn();
        server.expect(org.springframework.test.web.client.ExpectedCount.twice(), requestTo(BASE + "/api/me"))
                .andRespond(withException(new IOException("refused")));

        assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class);
    }

    @Test
    void aServerErrorIsReportedAsUnavailable() {
        expectSignIn();
        server.expect(org.springframework.test.web.client.ExpectedCount.twice(), requestTo(BASE + "/api/me"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class);
    }

    @Test
    void theCollectedTokenIsReturned() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/access-requests/a1/token"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer service-jwt"))
                .andRespond(withSuccess("{\"token\":\"secret-token\"}", MediaType.APPLICATION_JSON));

        assertThat(client.collectToken("a1")).isEqualTo("secret-token");
    }

    @Test
    void systemCallsUseTheApisOwnLoginOnceAndNameTheCompany() {
        server.expect(once(), requestTo(TOKEN_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(java.util.Map.of(
                        "grant_type", "client_credentials", "client_id", "aqua-grow-api",
                        "client_secret", "s3cret")))
                .andRespond(withSuccess("{\"access_token\":\"system-jwt\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/system/access/a1/close"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer system-jwt"))
                .andExpect(content().json("{\"companyId\":\"c1\"}"))
                .andRespond(withSuccess(accessJson("a1", "CLOSED"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/system/draws/cancel"))
                .andExpect(header("Authorization", "Bearer system-jwt"))
                .andExpect(content().json("{\"companyId\":\"c1\",\"key\":\"k-9\"}"))
                .andRespond(withSuccess("{\"issues\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.systemCloseAccess("c1", "a1").status()).isEqualTo("CLOSED");
        assertThat(client.systemCancelDraw("c1", "k-9").issues()).isEmpty();
        server.verify();
    }

    @Test
    void systemCallsWorkWithoutASignedInUser() {
        company = null;
        server.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"system-jwt\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/system/draws/i1/returns"))
                .andExpect(header("Authorization", "Bearer system-jwt"))
                .andExpect(header("Idempotency-Key", "k-2"))
                .andExpect(content().json("{\"companyId\":\"c1\",\"kg\":5}"))
                .andRespond(withSuccess("{\"issueId\":\"i1\",\"kg\":5,\"remainingKg\":0}",
                        MediaType.APPLICATION_JSON));

        WarehouseApi.ReturnResult result = client.systemReturn("k-2", "c1", "i1", new BigDecimal("5"));

        assertThat(result.remainingKg()).isEqualByComparingTo("0");
    }

    @Test
    void aRefusedSystemTokenIsDroppedAndFetchedAgain() {
        server.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"old-jwt\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/system/access/a1/close"))
                .andExpect(header("Authorization", "Bearer old-jwt"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"new-jwt\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/system/access/a1/close"))
                .andExpect(header("Authorization", "Bearer new-jwt"))
                .andRespond(withSuccess(accessJson("a1", "CLOSED"), MediaType.APPLICATION_JSON));

        assertThat(client.systemCloseAccess("c1", "a1").status()).isEqualTo("CLOSED");
        server.verify();
    }

    @Test
    void aFailedSystemLoginIsReportedAsUnavailable() {
        server.expect(org.springframework.test.web.client.ExpectedCount.twice(), requestTo(TOKEN_URI))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"invalid_client\"}"));

        assertThatThrownBy(() -> client.systemCloseAccess("c1", "a1"))
                .isInstanceOf(WarehouseUnavailableException.class);
    }

    @Test
    void aDrawSendsItsKeyAndTheFeedToken() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/draws"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer service-jwt"))
                .andExpect(header("Idempotency-Key", "k-3"))
                .andExpect(header("X-Feed-Token", "secret-token"))
                .andExpect(content().json("{\"accessId\":\"a1\",\"feedType\":\"Grower\","
                        + "\"lines\":[{\"feedingDate\":\"2026-12-19\",\"kg\":40}]}"))
                .andRespond(withSuccess("{\"issues\":[{\"issueId\":\"i1\",\"feedingDate\":\"2026-12-19\","
                        + "\"kg\":40,\"pricePerKg\":1.5}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/draws/i1/returns"))
                .andExpect(header("Idempotency-Key", "k-4"))
                .andExpect(headerDoesNotExist("X-Feed-Token"))
                .andRespond(withSuccess("{\"issueId\":\"i1\",\"kg\":10,\"remainingKg\":30}",
                        MediaType.APPLICATION_JSON));

        WarehouseApi.DrawResult drawn = client.draw("k-3", "secret-token", new WarehouseApi.DrawRequest("a1",
                "Grower", List.of(new WarehouseApi.DrawRequest.Line(LocalDate.of(2026, 12, 19),
                new BigDecimal("40"))), List.of()));
        WarehouseApi.ReturnResult returned = client.returnFeed("k-4", "i1", new BigDecimal("10"));

        assertThat(drawn.issues()).singleElement().satisfies(issue -> assertThat(issue.issueId()).isEqualTo("i1"));
        assertThat(returned.remainingKg()).isEqualByComparingTo("30");
        server.verify();
    }

    @Test
    void aStoredDrawIsSentAsExactlyTheGivenBytes() {
        expectSignIn();
        String body = "{\"accessId\":\"a1\",\"feedType\":\"Grower\",\"lines\":[{\"feedingDate\":\"2026-12-19\","
                + "\"kg\":40.000}],\"replacesIssueIds\":[]}";
        server.expect(requestTo(BASE + "/api/draws"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer service-jwt"))
                .andExpect(header("Idempotency-Key", "k-5"))
                .andExpect(header("X-Feed-Token", "secret-token"))
                .andExpect(content().string(body))
                .andRespond(withSuccess("{\"issues\":[{\"issueId\":\"i1\",\"feedingDate\":\"2026-12-19\","
                        + "\"kg\":40,\"pricePerKg\":1.5}]}", MediaType.APPLICATION_JSON));

        WarehouseApi.DrawResult drawn = client.draw("k-5", "secret-token", body);

        assertThat(drawn.issues()).singleElement().satisfies(issue -> assertThat(issue.issueId()).isEqualTo("i1"));
        server.verify();
    }

    @Test
    void readsAvailabilityAndTheCompanysRequests() {
        expectSignIn();
        server.expect(requestTo(BASE + "/api/availability"))
                .andRespond(withSuccess("[{\"feedType\":\"Grower\",\"availableKg\":120.5}]",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/access-requests/mine"))
                .andRespond(withSuccess("[" + accessJson("a1", "APPROVED") + "]", MediaType.APPLICATION_JSON));

        assertThat(client.availability()).singleElement()
                .satisfies(row -> assertThat(row.availableKg()).isEqualByComparingTo("120.5"));
        assertThat(client.myAccesses()).singleElement()
                .satisfies(access -> assertThat(access.batchName()).isEqualTo("B 1"));
    }

    @Test
    void aUserCallWithoutASignedInUserIsRefusedWithoutCallingTheWarehouse() {
        company = null;

        assertThatThrownBy(() -> client.me()).isInstanceOf(BusinessException.class);
        server.verify();
    }

    static String accessJson(String id, String status) {
        return "{\"id\":\"" + id + "\",\"companyId\":\"c1\",\"companyName\":null,\"accountId\":\"t1\","
                + "\"batchId\":\"b1\",\"batchName\":\"B 1\",\"pondNames\":[\"P1\"],"
                + "\"requestedFeedTypes\":[\"Grower\"],\"expectedKgPerDay\":100,\"requestedFrom\":\"2026-12-01\","
                + "\"requestedTo\":\"2027-03-01\",\"feedTypes\":[],\"maxKgPerDay\":null,\"validFrom\":null,"
                + "\"validTo\":null,\"status\":\"" + status + "\",\"expired\":false,\"tokenIssued\":false,"
                + "\"createdAt\":\"2026-12-19T08:00:00Z\",\"decidedAt\":null}";
    }
}
