package com.aquagrow.warehouse.direct;

import com.aquagrow.warehouse.contract.FeedWarehouse;
import com.aquagrow.warehouse.contract.FeedWarehouseRefusal;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.warehouse.contract.WarehouseCompany;
import com.aquagrow.warehouse.dto.DrawRequest;
import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.exception.GlobalExceptionHandler;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.TenantIsolationException;
import com.aquagrow.warehouse.service.CompanyService;
import com.aquagrow.warehouse.support.Logins;
import com.aquagrow.warehouse.support.PostgresContainerConfig;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.Session;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.exc.InvalidDefinitionException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** A direct call and the same call over REST are one and the same, for the caller and for the database. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class DirectFeedWarehouseTest {

    private static final WarehouseCompany C1 = company("c1", "c1");
    private static final WarehouseCompany C2 = company("c2", "c2");
    private static final String LONG = "x".repeat(256);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired FeedWarehouse warehouse;
    @Autowired DataSource dataSource;
    @Autowired EntityManagerFactory entityManagers;
    @MockitoSpyBean CompanyService companyService;

    private final LocalDate today = LocalDate.now(ZoneId.of("Africa/Johannesburg"));

    private String accessId;
    private String token;
    private String issueId;

    @BeforeEach
    void setUp() throws Exception {
        clear();
        jdbc.update("insert into warehouse.companies (tenant_id, name, status, version) values "
                + "('c1', 'Blue Farm', 'ACTIVE', 0), ('c2', 'Green Farm', 'ACTIVE', 0)");
        jdbc.update("insert into warehouse.stock_items (id, tenant_id, feed_type, feed_key, on_hand_kg, "
                + "selling_price, version) values ('item-g', 'operator', 'Grower', 'grower', 100, 2.50, 0)");
        accessId = JsonPath.read(ok(keyed(post("/api/access-requests"), "ask-1", accessBody("batch-1", "Batch 1"))
                .with(user("c1", "c1"))), "$.id");
        ok(body(post("/api/operator/access-requests/" + accessId + "/approve"), """
                {"feedTypes":["Grower"],"maxKgPerDay":120,"validFrom":"%s","validTo":"%s"}"""
                .formatted(today.minusDays(5), today.plusDays(5)))
                .with(jwt().jwt(j -> j.claim("tenant_id", "operator"))
                        .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"))));
        token = JsonPath.read(ok(post("/api/access-requests/" + accessId + "/token").with(user("c1", "c1"))),
                "$.token");
    }

    @AfterEach
    void clear() {
        for (String table : List.of("feed_issues", "reservations", "idempotency_keys", "company_prices",
                "stock_movements", "stock_items", "feed_access_changes", "feed_access", "companies")) {
            jdbc.update("delete from warehouse." + table);
        }
    }

    // ---- Request keys ----

    @ParameterizedTest
    @ValueSource(strings = {"10", "10.0", "10.50"})
    void aKeyUsedOverRestIsReplayedDirectly(String kg) throws Exception {
        WarehouseApi.DrawResult first = drawnOverRest("d-1", drawBody(kg));

        WarehouseApi.DrawResult repeat = direct(w -> w.draw(C1, "d-1", token, drawBody(kg)));

        assertThat(repeat).isEqualTo(first);
        assertThat(issues()).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"10", "10.0", "10.50"})
    void aKeyUsedDirectlyIsReplayedOverRest(String kg) throws Exception {
        WarehouseApi.DrawResult first = direct(w -> w.draw(C1, "d-1", token, drawBody(kg)));

        assertThat(drawnOverRest("d-1", drawBody(kg))).isEqualTo(first);
        assertThat(issues()).isOne();
    }

    @Test
    void nullsAndUnknownFieldsAreTheSameRequestOnBothPaths() throws Exception {
        String body = """
                {"later":{"a":1},"replacesIssueIds":null,"feedType":"Grower","accessId":"%s",
                 "lines":[{"kg":1.0E+1,"feedingDate":"%s"}]}""".formatted(accessId, today);
        WarehouseApi.DrawResult first = drawnOverRest("d-1", body);

        WarehouseApi.DrawResult repeat = direct(w -> w.draw(C1, "d-1", token, body));

        assertThat(repeat).isEqualTo(first);
        assertThat(issues()).isOne();
    }

    @Test
    void aRequestForAccessOrAChangeIsReplayedOnTheOtherPath() throws Exception {
        assertThat(direct(w -> w.requestAccess(C1, "ask-1", accessBody("batch-1", "Batch 1"))).id())
                .isEqualTo(accessId);

        var wanted = new WarehouseApi.AccessChangeRequest(List.of("Grower"), new BigDecimal("150.0"),
                today.plusDays(9));
        WarehouseApi.AccessChange change = direct(w -> w.changeAccess(C1, "ch-1", accessId, wanted));
        String overRest = ok(keyed(post("/api/access-requests/" + accessId + "/changes"), "ch-1",
                json.writeValueAsString(wanted)).with(user("c1", "c1")));

        assertThat(json.readValue(overRest, WarehouseApi.AccessChange.class)).isEqualTo(change);
        assertThat(count("feed_access")).isOne();
        assertThat(count("feed_access_changes")).isOne();
    }

    /** The server strips the blanks around a header, so a key or token has none over REST. */
    @Test
    void aKeyAndTokenLoseTheBlanksAroundThem() throws Exception {
        WarehouseApi.DrawResult first = direct(w -> w.draw(C1, " d-1 ", " " + token + " ", drawBody("10")));

        assertThat(drawnOverRest("d-1", drawBody("10"))).isEqualTo(first);
    }

    @Test
    void aRestDrawCanBeUndoneDirectly() throws Exception {
        WarehouseApi.DrawResult drawn = drawnOverRest("d-1", drawBody("10"));

        assertThat(direct(w -> w.systemCancelDraw("c1", "d-1")).issues()).extracting(i -> i.issueId())
                .containsExactly(drawn.issues().getFirst().issueId());
        direct(w -> w.systemCancelDraw("c1", "d-1"));

        assertThat(onHand()).isEqualByComparingTo("100");
        assertThat(refusal(w -> w.draw(C1, "d-1", token, drawBody("10"))).getStatus()).isEqualTo(409);
        assertThat(perform(drawOverRest("d-1", drawBody("10"))).getStatus()).isEqualTo(409);
    }

    @Test
    void aReturnFinishedOnTheOtherPathHappensOnce() throws Exception {
        String issue = drawnOverRest("d-1", drawBody("10")).issues().getFirst().issueId();

        ok(keyed(post("/api/draws/" + issue + "/returns"), "r-1", "{\"kg\":4.0}").with(user("c1", "c1")));
        assertThat(direct(w -> w.systemReturn("r-1", "c1", issue, new BigDecimal("4"))).remainingKg())
                .isEqualByComparingTo("6");
        assertThat(onHand()).isEqualByComparingTo("94");

        direct(w -> w.returnFeed(C1, "r-2", issue, new BigDecimal("1")));
        ok(keyed(post("/api/system/draws/" + issue + "/returns"), "r-2", "{\"companyId\":\"c1\",\"kg\":1.00}")
                .with(Logins.recovery()));
        assertThat(onHand()).isEqualByComparingTo("95");
    }

    // ---- Refusals ----

    /** The same request on both paths. It is made after a draw under the key "used" and a cancel of "burned". */
    private record Refused(String name, int status,
                           Function<DirectFeedWarehouseTest, MockHttpServletRequestBuilder> rest,
                           BiFunction<DirectFeedWarehouseTest, FeedWarehouse, Object> direct) {

        @Override
        public String toString() {
            return status + " " + name;
        }
    }

    private static Refused draw(String name, int status, WarehouseCompany company, String key, boolean withToken,
                                Function<DirectFeedWarehouseTest, String> body) {
        return new Refused("draw: " + name, status, t -> {
            MockHttpServletRequestBuilder request = keyed(post("/api/draws"), key, body.apply(t))
                    .with(user(company.accountId(), company.companyId()));
            return withToken ? request.header("X-Feed-Token", t.token) : request;
        }, (t, w) -> w.draw(company, key, withToken ? t.token : null, body.apply(t)));
    }

    private static Refused draw(String name, int status, String key, String body) {
        return draw(name, status, C1, key, true, t -> body);
    }

    private static Refused giveBack(String name, int status, WarehouseCompany company, String key, String kg) {
        return new Refused("return: " + name, status,
                t -> keyed(post("/api/draws/" + t.issueId + "/returns"), key, "{\"kg\":" + kg + "}")
                        .with(user(company.accountId(), company.companyId())),
                (t, w) -> w.returnFeed(company, key, t.issueId, kg == null ? null : new BigDecimal(kg)));
    }

    private static Refused systemReturn(String name, int status, String companyId, String key, String kg) {
        return new Refused("system return: " + name, status,
                t -> keyed(post("/api/system/draws/" + t.issueId + "/returns"), key,
                        "{\"companyId\":" + quoted(companyId) + ",\"kg\":" + kg + "}").with(Logins.recovery()),
                (t, w) -> w.systemReturn(key, companyId, t.issueId, kg == null ? null : new BigDecimal(kg)));
    }

    private static Refused cancel(String name, int status, String companyId, String key) {
        return new Refused("system cancel: " + name, status,
                t -> body(post("/api/system/draws/cancel"),
                        "{\"companyId\":" + quoted(companyId) + ",\"key\":" + quoted(key) + "}")
                        .with(Logins.recovery()),
                (t, w) -> w.systemCancelDraw(companyId, key));
    }

    private static Refused ask(String name, int status, String key, Function<DirectFeedWarehouseTest, String> body) {
        return new Refused("access: " + name, status,
                t -> keyed(post("/api/access-requests"), key, body.apply(t)).with(user("c1", "c1")),
                (t, w) -> w.requestAccess(C1, key, body.apply(t)));
    }

    private static Refused change(String name, int status, WarehouseCompany company, String key, List<String> feedTypes,
                                  String kg) {
        Function<DirectFeedWarehouseTest, WarehouseApi.AccessChangeRequest> wanted =
                t -> new WarehouseApi.AccessChangeRequest(feedTypes, new BigDecimal(kg), t.today.plusDays(5));
        return new Refused("change: " + name, status,
                t -> keyed(post("/api/access-requests/" + t.accessId + "/changes"), key,
                        t.json.writeValueAsString(wanted.apply(t)))
                        .with(user(company.accountId(), company.companyId())),
                (t, w) -> w.changeAccess(company, key, t.accessId, wanted.apply(t)));
    }

    private static Refused enrol(String name, int status, String companyId, String companyName) {
        return new Refused("enrolment: " + name, status,
                t -> body(post("/api/enrolment"), "{\"name\":" + quoted(companyName) + "}")
                        .with(user(companyId, companyId)),
                (t, w) -> w.requestEnrolment(company(companyId, companyId), companyName));
    }

    private static Refused collect(String name, int status, WarehouseCompany company) {
        return new Refused("token: " + name, status,
                t -> post("/api/access-requests/" + t.accessId + "/token")
                        .with(user(company.accountId(), company.companyId())),
                (t, w) -> w.collectToken(company, t.accessId));
    }

    private static Refused close(String name, int status, String companyId, String accessId) {
        return new Refused("system close: " + name, status,
                t -> body(post("/api/system/access/" + (accessId == null ? t.accessId : accessId) + "/close"),
                        "{\"companyId\":" + quoted(companyId) + "}").with(Logins.recovery()),
                (t, w) -> w.systemCloseAccess(companyId, accessId == null ? t.accessId : accessId));
    }

    static Stream<Refused> refusals() {
        List<String> grower = List.of("Grower");
        return Stream.of(
                // Validation
                ask("no batch", 400, "k", t -> t.accessBody("", "Batch 2")),
                ask("a field missing", 400, "k", t -> "{}"),
                change("no feed type", 400, C1, "k", List.of(), "150"),
                change("a blank feed type", 400, C1, "k", List.of(" "), "150"),
                enrol("no name", 400, "c3", null),
                enrol("a blank name", 400, "c3", " "),
                enrol("a long name", 400, "c3", LONG),
                // Bodies that cannot be read
                draw("not JSON", 400, "k", "{not json"),
                draw("an empty body", 400, "k", ""),
                draw("a null body", 400, "k", "null"),
                draw("more after the body", 400, "k", "{} {}"),
                draw("a weight that is no number", 400, "k", "{\"lines\":[{\"kg\":\"ten\"}]}"),
                draw("a date that is no date", 400, "k", "{\"lines\":[{\"feedingDate\":\"soon\"}]}"),
                draw("a list that is no list", 400, "k", "{\"lines\":7}"),
                ask("not JSON", 400, "k", t -> "{not json"),
                // Keys. A missing one is noticed before the body is looked at, a blank or long one after
                draw("no key", 400, null, "{not json"),
                ask("no key", 400, null, t -> "{}"),
                change("no key", 400, C1, null, List.of(), "150"),
                giveBack("no key", 400, C1, null, "1"),
                systemReturn("no key", 400, "c1", null, "1"),
                draw("a blank key", 400, "", "{}"),
                draw("a blank key and a bad body", 400, "", "{not json"),
                ask("a blank key and a bad request", 400, "", t -> "{}"),
                giveBack("a blank key", 400, C1, "", "1"),
                draw("a long key", 400, LONG, "{}"),
                systemReturn("a long key", 400, "c1", LONG, "1"),
                cancel("no key", 400, "c1", null),
                cancel("a long key", 400, "c1", LONG),
                draw("a key of another draw", 422, C1, "used", true, t -> t.drawBody("2")),
                draw("a key of the same draw written otherwise", 422, C1, "used", true, t -> t.drawBody("1.0")),
                draw("a key of another account", 422, company("c1", "c1-north"), "used", true, t -> t.drawBody("1")),
                giveBack("a key of a draw", 422, C1, "used", "1"),
                cancel("a key of a request for access", 422, "c1", "ask-1"),
                draw("a cancelled key", 409, C1, "burned", true, t -> t.drawBody("1")),
                // The warehouse's rules
                draw("no token", 400, C1, "k", false, t -> t.drawBody("1")),
                draw("an empty request", 400, "k", "{}"),
                draw("no weight", 400, C1, "k", true, t -> t.drawBody("null")),
                draw("too much", 400, C1, "k", true, t -> t.drawBody("100")),
                draw("a company that is not enrolled", 400, company("c9", "c9"), "k", true, t -> t.drawBody("1")),
                draw("another account", 400, company("c1", "c1-north"), "k", true, t -> t.drawBody("1")),
                ask("an open access", 400, "k", t -> t.accessBody("batch-1", "Batch 1")),
                change("nothing changed", 400, C1, "k", grower, "120"),
                giveBack("no weight", 400, C1, "k", null),
                giveBack("too much", 400, C1, "k", "1.5"),
                giveBack("another account", 400, company("c1", "c1-north"), "k", "1"),
                collect("another account", 400, company("c1", "c1-north")),
                enrol("enrolled already", 400, "c1", "Blue Farm"),
                systemReturn("no company", 400, null, "k", "1"),
                systemReturn("another company", 400, "c2", "k", "1"),
                systemReturn("no weight", 400, "c1", "k", null),
                cancel("no company", 400, null, "k"),
                close("no company", 400, null, null),
                close("another company", 400, "c2", null),
                close("no such access", 400, "c1", "nowhere"),
                // Another company's records
                draw("another company", 404, C2, "k", true, t -> t.drawBody("1")),
                giveBack("another company", 404, C2, "k", "1"),
                change("another company", 404, C2, "k", grower, "150"),
                collect("another company", 404, C2),
                // The database refuses the text
                ask("a zero byte", 409, "k", t -> t.accessBody("batch-2", "a\\u0000b")),
                // No company
                draw("a blank company", 403, company(" ", " "), "k", true, t -> t.drawBody("1")),
                draw("a long company", 403, company(LONG, "c1"), "k", true, t -> t.drawBody("1")),
                collect("a blank company", 403, company("", "c1")));
    }

    @ParameterizedTest
    @MethodSource("refusals")
    void refusalsMatchRest(Refused refused) throws Exception {
        issueId = drawnOverRest("used", drawBody("1")).issues().getFirst().issueId();
        ok(body(post("/api/system/draws/cancel"), "{\"companyId\":\"c1\",\"key\":\"burned\"}")
                .with(Logins.recovery()));

        MockHttpServletResponse overRest = perform(refused.rest().apply(this));
        FeedWarehouseRefusal directly = refusal(w -> refused.direct().apply(this, w));

        assertThat(overRest.getStatus()).isEqualTo(refused.status());
        assertThat(directly.getStatus()).isEqualTo(refused.status());
        assertThat(directly.getMessage()).isNotBlank().isEqualTo(messageOf(overRest));
        assertThat(onHand()).isEqualByComparingTo("99");
    }

    static Stream<RuntimeException> refusedExceptions() {
        return Stream.of(
                new BusinessException("Its own"),
                new IllegalArgumentException("Its own"),
                new NumberFormatException("Its own"),
                new AccessDeniedException("secret detail"),
                new TenantIsolationException(TenantIsolationException.Kind.NOT_FOUND),
                new TenantIsolationException(TenantIsolationException.Kind.FORBIDDEN),
                new IllegalStateException(new TenantIsolationException(TenantIsolationException.Kind.NOT_FOUND)),
                new IllegalStateException(new TenantIsolationException(TenantIsolationException.Kind.FORBIDDEN)),
                new DataIntegrityViolationException("secret detail"),
                new ConstraintViolationException("secret detail", new SQLException("secret detail"), "uq"),
                new ObjectOptimisticLockingFailureException(Object.class, "secret detail"),
                new OptimisticLockException("secret detail"),
                // From a handler the exception handler inherits
                new ResponseStatusException(HttpStatus.CONFLICT, "Its own"));
    }

    @ParameterizedTest
    @MethodSource("refusedExceptions")
    void everyExceptionRestRefusesIsRefusedAlike(RuntimeException thrown) throws Exception {
        doThrow(thrown).when(companyService).findCurrent();

        MockHttpServletResponse overRest = perform(get("/api/me").with(user("c1", "c1")));
        FeedWarehouseRefusal directly = refusal(w -> w.me(C1));

        assertThat(overRest.getStatus()).isBetween(400, 499);
        assertThat(directly.getStatus()).isEqualTo(overRest.getStatus());
        assertThat(directly.getMessage()).isEqualTo(messageOf(overRest)).doesNotContain("secret");
    }

    /** Over REST a 500, which leaves farm's draw pending: it must not look like a refusal. */
    @Test
    void anythingElseIsNoRefusal() throws Exception {
        RuntimeException broken = new IllegalStateException("broken");
        doThrow(broken).when(companyService).findCurrent();

        assertThat(perform(get("/api/me").with(user("c1", "c1"))).getStatus()).isEqualTo(500);
        assertThat(catchThrowableOfType(RuntimeException.class, () -> direct(w -> w.me(C1)))).isSameAs(broken);
    }

    /** The connection goes after the last statement: the stored answer cannot be written, so nothing is kept. */
    @Test
    void aDrawThatFailsAtCommitIsNoRefusalAndLeavesNothingOnEitherPath() throws Exception {
        loseTheConnectionBeforeCommit();
        assertThat(perform(drawOverRest("d-rest", drawBody("10"))).getStatus()).isEqualTo(500);
        assertNothingDrawn();

        loseTheConnectionBeforeCommit();
        assertThat(catchThrowableOfType(RuntimeException.class,
                () -> direct(w -> w.draw(C1, "d-direct", token, drawBody("10")))))
                .isNotNull().isNotInstanceOf(FeedWarehouseRefusal.class);
        assertNothingDrawn();

        // Each key can still be used, on the other path too
        direct(w -> w.draw(C1, "d-rest", token, drawBody("10")));
        drawnOverRest("d-direct", drawBody("10"));
        assertThat(issues()).isEqualTo(2);
    }

    private void loseTheConnectionBeforeCommit() {
        doAnswer(call -> {
            Integer connection = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCompletion() {
                    // From another connection; waits until this one has ended
                    assertThat(CompletableFuture.supplyAsync(() -> jdbc.queryForObject(
                            "select pg_terminate_backend(?, 5000)", Boolean.class, connection)).join()).isTrue();
                }
            });
            return call.callRealMethod();
        }).doCallRealMethod().when(companyService).requireEnrolled();
    }

    private void assertNothingDrawn() {
        assertThat(issues()).isZero();
        assertThat(onHand()).isEqualByComparingTo("100");
        assertThat(jdbc.queryForList("select idem_key from warehouse.idempotency_keys", String.class))
                .containsExactly("ask-1");
    }

    /** Over REST a 500 as well: the request may be fine. */
    @Test
    void aRequestTypeThatCannotBeReadAtAllIsNoRefusal() {
        JsonMapper broken = JsonMapper.builder().addModule(new SimpleModule().addDeserializer(DrawRequest.class,
                new ValueDeserializer<>() {
                    @Override
                    public DrawRequest deserialize(JsonParser parser, DeserializationContext context) {
                        return context.reportBadDefinition(DrawRequest.class, "broken");
                    }
                })).build();
        // It gets no further than the body, so it needs no controllers
        FeedWarehouse unable = new DirectFeedWarehouse(null, null, null, null, null, null,
                new GlobalExceptionHandler(), broken, null);

        assertThat(catchThrowableOfType(RuntimeException.class, () -> direct(w -> unable.draw(C1, "k", "t", "{}"))))
                .isInstanceOf(InvalidDefinitionException.class);
    }

    // ---- The thread ----

    @Test
    void aThreadWithACallerIsRefusedAndKeepsItsCaller() {
        direct(w -> {
            Caller outer = new Caller("c2", "c2", null, false, true);
            CallerContext.set(outer);

            assertNotAnsweredHere(w);

            assertThat(CallerContext.get()).isSameAs(outer);
            return null;
        });
    }

    @Test
    void aThreadWithATransactionIsRefusedAndKeepsItsTransaction() {
        direct(w -> {
            // Another module's: not the warehouse's own manager, so there is no session either
            new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(status -> {
                jdbc.update("update warehouse.companies set name = 'Outer' where tenant_id = 'c1'");

                assertNotAnsweredHere(w);

                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                assertThat(status.isRollbackOnly()).isFalse();
                assertThat(CallerContext.get()).isNull();
            });
            return null;
        });
        assertThat(jdbc.queryForObject("select name from warehouse.companies where tenant_id = 'c1'", String.class))
                .isEqualTo("Outer");
    }

    @Test
    void aThreadWithTransactionSynchronizationIsRefusedAndKeepsIt() {
        direct(w -> {
            TransactionSynchronizationManager.initSynchronization();
            TransactionSynchronization outer = new TransactionSynchronization() {
            };
            TransactionSynchronizationManager.registerSynchronization(outer);

            assertNotAnsweredHere(w);

            assertThat(TransactionSynchronizationManager.getSynchronizations()).containsExactly(outer);
            assertThat(CallerContext.get()).isNull();
            return null;
        });
    }

    @Test
    void aThreadWithASessionIsRefusedAndKeepsItsSessionAndFilter() {
        direct(w -> {
            Object module = new Object();
            try (EntityManager outer = entityManagers.createEntityManager()) {
                Session session = outer.unwrap(Session.class);
                session.enableFilter("tenantFilter").setParameter("tenantId", "c2");
                EntityManagerHolder holder = new EntityManagerHolder(outer);
                TransactionSynchronizationManager.bindResource(module, holder);

                assertNotAnsweredHere(w);

                assertThat(TransactionSynchronizationManager.getResource(module)).isSameAs(holder);
                assertThat(session.isOpen()).isTrue();
                assertThat(session.getEnabledFilter("tenantFilter")).isNotNull();
                assertThat(session.createQuery("select c.tenantId from Company c", String.class).list())
                        .containsExactly("c2");
                assertThat(CallerContext.get()).isNull();
            }
            return null;
        });
    }

    /** Not a refusal, also when there would be one: farm must not take a mistake of its own for an answer. */
    private static void assertNotAnsweredHere(FeedWarehouse w) {
        for (Runnable call : List.<Runnable>of(() -> w.me(C1), () -> w.me(company(" ", " ")),
                () -> w.systemCancelDraw("c1", "d-1"))) {
            assertThat(catchThrowableOfType(IllegalStateException.class, call::run)).isNotNull()
                    .hasMessageContaining("thread");
        }
    }

    // ---- The caller ----

    @Test
    void anotherCompanySeesNothing() {
        assertThat(accessesOf(C1)).hasSize(1);
        assertThat(accessesOf(C2)).isEmpty();
        assertThat(refusal(w -> w.draw(C2, "d-1", token, drawBody("10"))).getStatus()).isEqualTo(404);
        assertThat(issues()).isZero();
    }

    @Test
    void aCallNeedsACompany() {
        for (String companyId : new String[] {null, "", " ", LONG}) {
            FeedWarehouseRefusal refusal = refusal(w -> w.myAccesses(company(companyId, "c1")));

            assertThat(refusal.getStatus()).isEqualTo(403);
            assertThat(refusal.getMessage()).isEqualTo("No company named");
        }
    }

    @Test
    void theAccountIsTheCompanyWhenNoneIsNamed() {
        for (String accountId : new String[] {null, " ", LONG, " c1 "}) {
            assertThat(direct(w -> w.draw(company(" c1 ", accountId), "d-1", token, drawBody("10"))).issues())
                    .hasSize(1);
        }
        assertThat(issues()).isOne();
        assertThat(jdbc.queryForObject("select account_id from warehouse.feed_issues", String.class))
                .isEqualTo("c1");
    }

    @Test
    void theCallerIsClearedAfterEveryCall() {
        direct(w -> {
            w.me(C1);
            assertThat(CallerContext.get()).isNull();
            assertThat(catchThrowableOfType(FeedWarehouseRefusal.class, () -> w.draw(C1, "d-1", null, "{}")))
                    .isNotNull();
            assertThat(CallerContext.get()).isNull();
            w.systemCancelDraw("c1", "d-1");
            assertThat(CallerContext.get()).isNull();
            assertThat(catchThrowableOfType(FeedWarehouseRefusal.class, () -> w.systemCancelDraw(null, "d-1")))
                    .isNotNull();
            assertThat(CallerContext.get()).isNull();
            doThrow(new IllegalStateException("broken")).when(companyService).findCurrent();
            assertThat(catchThrowableOfType(IllegalStateException.class, () -> w.me(C1))).hasMessage("broken");
            assertThat(CallerContext.get()).isNull();
            return null;
        });
    }

    // ---- Answers ----

    @Test
    void answersEqualRest() throws Exception {
        direct(w -> w.changeAccess(C1, "ch-1", accessId, new WarehouseApi.AccessChangeRequest(
                List.of("Grower", "Starter"), new BigDecimal("150.50"), today.plusDays(9))));

        List<WarehouseApi.Access> accesses = accessesOf(C1);
        assertThat(accesses).isEqualTo(json.readValue(ok(get("/api/access-requests/mine").with(user("c1", "c1"))),
                new TypeReference<List<WarehouseApi.Access>>() {
                }));
        assertThat(accesses.getFirst().latestChange().askedMaxKgPerDay()).isEqualByComparingTo("150.5");

        List<WarehouseApi.Availability> availability = direct(w -> w.availability(C1));
        assertThat(availability).isEqualTo(json.readValue(ok(get("/api/availability").with(user("c1", "c1"))),
                new TypeReference<List<WarehouseApi.Availability>>() {
                }));
        assertThat(availability).hasSize(1);

        for (WarehouseCompany company : List.of(C1, company("c9", "c9"))) {
            String status = direct(w -> w.me(company));
            assertThat(status).isEqualTo(company == C1 ? "ACTIVE" : "NOT_ENROLLED").isEqualTo(json.readValue(
                    ok(get("/api/me").with(user(company.accountId(), company.companyId()))),
                    WarehouseApi.Me.class).status());
        }
    }

    @Test
    void theSystemClosesAnAccessAndRepeatsItLikeRest() throws Exception {
        WarehouseApi.Access closed = direct(w -> w.systemCloseAccess("c1", accessId));

        assertThat(closed.status()).isEqualTo("CLOSED");
        WarehouseApi.Access again = direct(w -> w.systemCloseAccess("c1", accessId));
        assertThat(again).isEqualTo(json.readValue(ok(body(post("/api/system/access/" + accessId + "/close"),
                "{\"companyId\":\"c1\"}").with(Logins.recovery())), WarehouseApi.Access.class));
    }

    @Test
    void aCompanyAsksToEnrolAsOverRest() throws Exception {
        String directly = direct(w -> w.requestEnrolment(company("c3", "c3"), " Red Farm "));
        String overRest = JsonPath.read(ok(body(post("/api/enrolment"), "{\"name\":\" Red Farm \"}")
                .with(user("c4", "c4"))), "$.status");

        assertThat(directly).isEqualTo("REQUESTED").isEqualTo(overRest);
        String row = "select name, status, version from warehouse.companies where tenant_id = ?";
        assertThat(jdbc.queryForMap(row, "c3")).containsEntry("name", "Red Farm")
                .isEqualTo(jdbc.queryForMap(row, "c4"));
    }

    @Test
    void theLogNamesTheCallerAndNeverTheToken(CapturedOutput output) {
        String collected = direct(w -> w.collectToken(C1, accessId));
        direct(w -> w.draw(C1, "d-1", collected, drawBody("10")));
        refusal(w -> w.draw(C1, "d-2", "guessed-token", drawBody("10")));
        refusal(w -> w.draw(C1, "d-3", collected, "{not json"));

        assertThat(output).contains("Direct call for company c1, account c1, user u1: draw")
                .doesNotContain(collected).doesNotContain("guessed-token");
    }

    // ---- Help ----

    /** On a thread of its own, as farm calls: no session, transaction, tenant or sign-in is there. */
    private <T> T direct(Function<FeedWarehouse, T> call) {
        CompletableFuture<T> answer = new CompletableFuture<>();
        Thread.ofPlatform().start(() -> {
            try {
                answer.complete(call.apply(warehouse));
            } catch (Throwable e) {
                answer.completeExceptionally(e);
            }
        });
        try {
            return answer.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException refused) {
                throw refused;
            }
            if (e.getCause() instanceof Error failed) {
                throw failed;
            }
            throw e;
        }
    }

    private List<WarehouseApi.Access> accessesOf(WarehouseCompany company) {
        return direct(w -> w.myAccesses(company));
    }

    private FeedWarehouseRefusal refusal(Function<FeedWarehouse, Object> call) {
        FeedWarehouseRefusal refusal = catchThrowableOfType(FeedWarehouseRefusal.class, () -> direct(call));
        assertThat(refusal).as("a refusal").isNotNull();
        return refusal;
    }

    private static WarehouseCompany company(String companyId, String accountId) {
        return new WarehouseCompany(companyId, accountId, null, "u1");
    }

    private static RequestPostProcessor user(String accountId, String companyId) {
        return Logins.farmApp(accountId, companyId);
    }

    private static MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request, String key,
                                                       String body) {
        return key == null ? body(request, body) : body(request, body).header("Idempotency-Key", key);
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private String ok(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = perform(request);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }

    /**
     * A filter refuses with the servlet's sendError, everything else with a body. For sendError ("No company named")
     * only the status is equal over real HTTP: Spring Boot leaves its message out of the body by default.
     */
    private static String messageOf(MockHttpServletResponse response) throws Exception {
        return response.getErrorMessage() != null ? response.getErrorMessage()
                : JsonPath.read(response.getContentAsString(), "$.message");
    }

    private MockHttpServletRequestBuilder drawOverRest(String key, String body) {
        return keyed(post("/api/draws"), key, body).header("X-Feed-Token", token).with(user("c1", "c1"));
    }

    private WarehouseApi.DrawResult drawnOverRest(String key, String body) throws Exception {
        return json.readValue(ok(drawOverRest(key, body)), WarehouseApi.DrawResult.class);
    }

    private String drawBody(String kg) {
        return """
                {"accessId":"%s","feedType":"Grower","lines":[{"feedingDate":"%s","kg":%s}]}"""
                .formatted(accessId, today, kg);
    }

    private String accessBody(String batchId, String batchName) {
        return """
                {"batchId":"%s","batchName":"%s","pondNames":["Pond A"],"feedTypes":["Grower"],
                 "expectedKgPerDay":120,"validFrom":"%s","validTo":"%s"}"""
                .formatted(batchId, batchName, today.minusDays(5), today.plusDays(5));
    }

    private int issues() {
        return count("feed_issues");
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from warehouse." + table, Integer.class);
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select on_hand_kg from warehouse.stock_items where id = 'item-g'",
                BigDecimal.class);
    }
}
