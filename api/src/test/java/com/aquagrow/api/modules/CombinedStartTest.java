package com.aquagrow.api.modules;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.DirectoryResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The api with warehouse and finance in one process, as production runs them: a process of its own, because the
 * settings come from environment variables, on a database that the separate services already filled.
 * <p>
 * One process serves every test that only reads from it. The test that stops it runs last. The feedings then run in
 * processes of their own.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CombinedStartTest {

    private static final String DB = "aquagrow";
    private static final String API = "aquagrow";
    private static final String WAREHOUSE = "aquagrow_warehouse";
    private static final String FINANCE = "aquagrow_finance";
    private static final String PASSWORD = "secret";
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    /** Of the warehouse. Read once, so that a run past midnight still names one day. */
    private static final LocalDate TODAY = LocalDate.now(ZONE);
    private static final String ISSUER = "http://sso.test/realms/aqua-grow";
    /** Takes seconds on a quiet machine. Long, because CI shares a Mac that can be busy enough to need minutes. */
    private static final Duration START_TIMEOUT = Duration.ofMinutes(15);

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:15-alpine")
            .withTmpFs(Map.of("/var/lib/postgresql/data", "rw"))
            .withCopyFileToContainer(
                    MountableFile.forHostPath(Path.of("../scripts/finance-db-user.sql")), "/tmp/finance.sql")
            .withCopyFileToContainer(
                    MountableFile.forHostPath(Path.of("../scripts/warehouse-db-user.sql")), "/tmp/warehouse.sql");

    @TempDir
    private static Path directory;

    private static RSAKey signingKey;
    private static HttpServer keyServer;
    /** What {@link #keyServer} was asked, as method and URI. The URI is absolute if it was asked as a proxy. */
    private static final List<String> KEY_SERVER_REQUESTS = new CopyOnWriteArrayList<>();
    private static List<Integer> releasedChangesets;
    private static Combined combined;

    @BeforeAll
    static void startOnTheDatabaseOfTheSeparateServices() throws Exception {
        POSTGRES.start();
        prepareDatabase();
        releasedChangesets = changesetCounts();
        serveSigningKey();

        combined = new Combined(Map.of());
        combined.awaitReady();
    }

    @AfterAll
    static void stop() {
        if (combined != null) {
            combined.close();
        }
        if (keyServer != null) {
            keyServer.stop(0);
        }
        POSTGRES.stop();
    }

    @Test
    void eachModuleSignsInAsItsOwnUser() throws Exception {
        assertThat(new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))
                .queryForList("select distinct usename::text from pg_stat_activity"
                        + " where datname = ? and backend_type = 'client backend'", String.class, DB))
                .containsExactlyInAnyOrder(API, WAREHOUSE, FINANCE);

        for (int port : combined.ports()) {
            assertThat(get(port, "/actuator/health/readiness").statusCode()).isEqualTo(200);
        }
    }

    @Test
    void eachPortServesOnlyItsOwnApi() throws Exception {
        assertThat(pathsOn(combined.apiPort)).contains("\"/api/ponds\"")
                .doesNotContain("\"/api/draws\"", "\"/api/expenses\"");
        assertThat(pathsOn(combined.warehousePort)).contains("\"/api/draws\"")
                .doesNotContain("\"/api/ponds\"", "\"/api/expenses\"");
        assertThat(pathsOn(combined.financePort)).contains("\"/api/expenses\"")
                .doesNotContain("\"/api/ponds\"", "\"/api/draws\"");
    }

    @Test
    void financeReadsTheFarmsHarvests() throws Exception {
        String company = newCompany();
        String harvestId = UUID.randomUUID().toString();
        database().update("insert into harvest_logs (id, tenant_id, date, revenue) values (?, ?, ?, ?)",
                harvestId, company, TODAY, 1250.5);
        User finance = new User(combined.financePort, company, "aqua-grow-finance", "Manager");

        assertThat(salesOf(finance).get("items")).singleElement().satisfies(sale -> {
            assertThat(sale.get("id").asString()).isEqualTo(harvestId);
            assertThat(sale.get("amount").asDecimal()).isEqualByComparingTo("1250.50");
        });
    }

    @Test
    void aPaidHarvestIsKept() throws Exception {
        String company = newCompany();
        String harvestId = UUID.randomUUID().toString();
        database().update("insert into harvest_logs (id, tenant_id, date, revenue, pond_id, fish_type_id, count)"
                + " values (?, ?, ?, ?, ?, ?, ?)", harvestId, company, TODAY, 1250.5, "pond-1", "type-1", 40);
        User farm = farmOf(combined, company);
        User finance = new User(combined.financePort, company, "aqua-grow-finance", "Manager");
        salesOf(finance);
        String paymentId = finance.send("POST", "/api/sales/" + harvestId + "/payments",
                Map.of("date", TODAY.toString(), "method", "BANK", "amount", 500))
                .get("payments").get(0).get("id").asString();

        HttpResponse<String> refused = HTTP.send(farm.request("DELETE", "/api/harvest-logs/" + harvestId, null,
                "unused"), HttpResponse.BodyHandlers.ofString());

        assertThat(refused.statusCode()).as(refused.body()).isEqualTo(400);
        assertThat(refused.body()).contains("This harvest has payments in finance. Reverse them there first.");
        assertThat(database().queryForList("select id from harvest_logs where tenant_id = ?", String.class, company))
                .containsExactly(harvestId);

        finance.send("POST", "/api/sale-payments/" + paymentId + "/reverse", Map.of("reason", "Entered by mistake"));
        farm.send("DELETE", "/api/harvest-logs/" + harvestId, null);

        assertThat(database().queryForList("select id from harvest_logs where tenant_id = ?", String.class, company))
                .isEmpty();
        assertThat(database().queryForObject("select balance from fish_stock_balances where tenant_id = ?"
                + " and pond_id = 'pond-1' and fish_type_id = 'type-1'", Integer.class, company)).isEqualTo(40);
    }

    /** The api is ready a moment before it hands its harvests to finance, which answers 503 until then. */
    private static JsonNode salesOf(User finance) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        HttpResponse<String> response;
        do {
            response = HTTP.send(finance.request("GET", "/api/sales", null, "unused"),
                    HttpResponse.BodyHandlers.ofString());
            Thread.sleep(100);
        } while (response.statusCode() == 503 && Instant.now().isBefore(deadline));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    @Test
    void eachPortAllowsOnlyItsOwnWebsites() throws Exception {
        for (int website : combined.ports()) {
            for (int port : combined.ports()) {
                assertThat(preflight(port, websiteOf(website))).as("website of %d on %d", website, port)
                        .isEqualTo(website == port ? 200 : 403);
            }
        }
    }

    @Test
    void eachPortRefusesATokenForAnotherModule() throws Exception {
        // Both name a client the warehouse accepts, so that only the audience can make it refuse finance's token
        String finance = token("aqua-grow-finance", "Manager");
        String warehouse = token("aqua-grow-warehouse", "warehouse-admin");

        assertThat(get(combined.financePort, "/api/expenses", finance)).isEqualTo(200);
        assertThat(get(combined.warehousePort, "/api/operator/orders", finance)).isEqualTo(401);
        assertThat(get(combined.warehousePort, "/api/operator/orders", warehouse)).isEqualTo(200);
        assertThat(get(combined.financePort, "/api/expenses", warehouse)).isEqualTo(401);
    }

    @Test
    void releasedChangesetsDoNotRunAgain() {
        assertThat(releasedChangesets).doesNotContain(0);
        assertThat(changesetCounts()).isEqualTo(releasedChangesets);
    }

    @Test
    void theFirstModuleSetsUpLoggingForAll() throws Exception {
        assertThat(combined.output()).doesNotContain("Error while converting string", "Unknown level constant");
    }

    @Test
    void aModuleWithoutItsDatabaseUserStopsTheProcess() throws Exception {
        try (Combined broken = new Combined(Map.of("FINANCE_SPRING_DATASOURCE_USERNAME", ""))) {
            assertThat(broken.exitCode(START_TIMEOUT)).as(broken::output).isEqualTo(1);
            // The warehouse was up by then, and finance did not turn to the api's user, whose settings were there
            assertThat(broken.output()).contains("Started WarehouseApplication")
                    .contains("password authentication failed for user \"${FINANCE_SPRING_DATASOURCE_USERNAME}\"")
                    .doesNotContain("Started FinanceApplication", "Started AquaGrowApiApplication");
        }
    }

    @Test
    @Order(Integer.MAX_VALUE)
    void apiStopsBeforeItsModules() throws Exception {
        combined.process.destroy(); // SIGTERM, as Kubernetes sends
        combined.exitCode(Duration.ofMinutes(5));

        assertThat(combined.output()).containsSubsequence(
                "AquaGrowHikariPool - Shutdown completed",
                "FinanceHikariPool - Shutdown initiated",
                "FinanceHikariPool - Shutdown completed",
                "WarehouseHikariPool - Shutdown initiated",
                "WarehouseHikariPool - Shutdown completed");
    }

    /**
     * Feedings of companies that feed from the warehouse. Every test has companies and a feed type of its own.
     * <p>
     * Every HTTP request of the process goes to {@link #keyServer} as its proxy, also one to localhost, so that a REST
     * call to the warehouse would be seen, whatever its address.
     */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class WithDirectCalls {

        /** So that a feeding is undone only where a test expects it, however slow the machine is. */
        static final Map<String, String> WITHOUT_RECOVERY = Map.of(
                "WAREHOUSE_DRAW_RECOVERY_DELAY", "PT24H", "WAREHOUSE_DRAW_RECOVERY_AFTER", "PT24H");

        Combined process;

        @BeforeAll
        void start() throws Exception {
            KEY_SERVER_REQUESTS.clear();
            Map<String, String> changes = new HashMap<>(route());
            changes.putAll(WITHOUT_RECOVERY);
            process = new Combined(changes);
            process.awaitReady();
        }

        @AfterAll
        void stop() {
            if (process != null) {
                process.close();
            }
        }

        @Test
        void aFeedingDrawsAndItsDeletionReturns() throws Exception {
            Customer customer = newCustomer(process);
            String key = UUID.randomUUID().toString();

            JsonNode fed = customer.feed("12.5", key);

            String logId = fed.get("id").asString();
            assertThat(customer.feed("12.5", key).get("id").asString()).as("the same request again").isEqualTo(logId);
            assertThat(customer.log(logId)).containsEntry("amount", 12.5).containsEntry("tenant_id",
                    customer.companyId());
            assertThat(customer.stock()).isEqualByComparingTo("87.5");
            Map<String, Object> issue = customer.issues().getFirst();
            assertThat(issue).containsEntry("account_id", customer.companyId())
                    .containsEntry("access_id", customer.accessId()).containsEntry("batch_id", customer.batchId())
                    .containsEntry("feed_type", customer.feedType());
            assertThat(customer.keys("draws.create")).hasSize(1);
            assertBothSidesMatch(customer);

            customer.farm().send("DELETE", "/api/feed-logs/" + logId, null);

            assertThat(customer.stock()).isEqualByComparingTo("100");
            assertThat(customer.logs()).isEmpty();
            assertThat(customer.issues()).singleElement().satisfies(returned ->
                    assertThat((BigDecimal) returned.get("returned_kg")).isEqualByComparingTo("12.5"));
            assertThat(database().queryForList("select return_key from feed_returns where tenant_id = ?"
                    + " and state = 'DONE' and kg = 12.5", String.class, customer.companyId()))
                    .hasSize(1).isEqualTo(customer.keys("draws.return"));
            assertBothSidesMatch(customer);
            assertRoute(process, customer);
        }

        @Test
        void companiesStayApartOnBothSides() throws Exception {
            Customer a = newCustomer(process);
            Customer b = newCustomer(process);
            String logOfA = a.feed("10").get("id").asString();

            // Farm's side: B's user names what belongs to A
            JsonNode seenByB = b.farm().send("GET", "/api/feed-access", null);
            assertThat(seenByB.get("accesses")).singleElement().satisfies(access ->
                    assertThat(access.get("id").asString()).isEqualTo(b.accessId()));
            assertThat(b.farm().send("GET", "/api/feed-access?batchId=" + a.batchId(), null).get("accesses"))
                    .isEmpty();
            assertThat(b.farm().refusal("POST", "/api/feed-logs", a.feeding("1")))
                    .contains("This batch has no access to warehouse feed");
            assertThat(b.farm().refusal("DELETE", "/api/feed-logs/" + logOfA, null)).contains("Not found");

            // The warehouse's side: as if farm had mixed up the two, B's record names A's access, with A's token
            assertThat(database().update("update feed_access_links b set access_id = a.access_id,"
                    + " feed_token = a.feed_token from feed_access_links a"
                    + " where a.tenant_id = ? and a.feed_token is not null and b.tenant_id = ?",
                    a.companyId(), b.companyId())).isEqualTo(1);
            assertThat(b.farm().refusal("POST", "/api/feed-logs", b.feeding("1"))).contains("\"Not found\"");
            // It was the warehouse that refused: the call went out for B. A 404 leaves the draw to the recovery
            assertThat(process.output()).containsPattern("Direct call for company " + b.companyId()
                    + ", account " + b.companyId() + ", user user: draw\\R");
            assertThat(b.drawStates()).containsExactly("PENDING");
            assertThat(b.issues()).isEmpty();
            assertThat(b.keys("draws.create")).isEmpty();
            assertThat(b.logs()).isEmpty();
            assertThat(b.stock()).isEqualByComparingTo("100");

            // Nothing of A has changed, and A still draws
            assertThat(a.stock()).isEqualByComparingTo("90");
            a.feed("5");
            assertThat(a.stock()).isEqualByComparingTo("85");
            assertThat(a.issues()).hasSize(2);
            assertBothSidesMatch(a);
            assertRoute(process, a);
            assertRoute(process, b);
        }

        @Test
        @Order(Integer.MAX_VALUE)
        void aKilledProcessLeavesNoLostFeed() throws Exception {
            Customer customer = newCustomer(process);
            String key = UUID.randomUUID().toString();
            try (Lock ignored = new Lock("lock table feed_logs in exclusive mode")) {
                CompletableFuture<HttpResponse<String>> answer = customer.feedAsync("10", key);
                await("farm to save the feeding", () -> answer.isDone() || waitingForALock(API) == 1);
                assertThat(answer).as(process::output).isNotDone();
                assertThat(customer.issues()).as("the draw is committed").hasSize(1);
                assertThat(customer.stock()).isEqualByComparingTo("90");

                process.process.destroyForcibly();

                assertThat(process.exitCode(Duration.ofMinutes(5))).as("128 + SIGKILL").isEqualTo(137);
                assertThat(answer).failsWithin(Duration.ofMinutes(1));
            }
            assertThat(customer.logs()).isEmpty();
            assertThat(customer.drawStates()).containsExactly("PENDING");
            assertThat(customer.stock()).isEqualByComparingTo("90");
            assertRoute(process, customer);

            KEY_SERVER_REQUESTS.clear();
            Map<String, String> changes = new HashMap<>(route());
            changes.put("WAREHOUSE_DRAW_RECOVERY_DELAY", "PT1S");
            changes.put("WAREHOUSE_DRAW_RECOVERY_AFTER", "PT1S");
            process = new Combined(changes);
            process.awaitReady();
            await("the recovery", () -> customer.drawStates().equals(List.of("UNDONE")));

            assertThat(customer.stock()).isEqualByComparingTo("100");
            assertThat(customer.issues()).singleElement().satisfies(issue ->
                    assertThat((BigDecimal) issue.get("returned_kg")).isEqualByComparingTo("10"));
            assertThat(customer.logs()).isEmpty();
            // The warehouse has cancelled the key, so a draw that comes late is refused
            assertThat(database().queryForList("select k.burned from warehouse.idempotency_keys k"
                    + " join feed_draws d on d.warehouse_key = k.idem_key and d.company_id = k.tenant_id"
                    + " where d.tenant_id = ?", Boolean.class, customer.companyId())).containsExactly(true);
            assertBothSidesMatch(customer);
            assertThat(KEY_SERVER_REQUESTS).as("only the recovery has used this process").isEmpty();
            // The user's retry under the same key says so and draws nothing
            assertThat(customer.in(process).farm().refusal("POST", "/api/feed-logs", customer.feeding("10"), key))
                    .contains("This feeding was not saved. Log it again.");
            assertThat(customer.stock()).isEqualByComparingTo("100");
        }

        /** Uses every call farm makes for a signed-in user. The recovery is in the test that kills the process. */
        @Test
        void noRestCallIsMade() throws Exception {
            String asking = newCompany();
            assertThat(farmOf(process, asking).send("POST", "/api/feed-access/enrolment", Map.of("name", "Asking"))
                    .get("companyStatus").asString()).isEqualTo("REQUESTED");
            Customer customer = newCustomer(process);
            JsonNode overview = customer.farm().send("GET", "/api/feed-access", null);
            assertThat(overview.get("reachable").asBoolean()).isTrue();
            assertThat(overview.get("availability")).anySatisfy(available ->
                    assertThat(available.get("feedType").asString()).isEqualTo(customer.feedType()));
            customer.farm().send("POST", "/api/feed-access/" + customer.accessId() + "/changes", Map.of("feedTypes",
                    List.of(customer.feedType()), "maxKgPerDay", 60, "validTo", TODAY.plusDays(40).toString()));
            String logId = customer.feed("1").get("id").asString();
            customer.farm().send("DELETE", "/api/feed-logs/" + logId, null);
            assertThat(customer.stock()).isEqualByComparingTo("100");

            for (String call : List.of("requestEnrolment", "me", "availability", "requestAccess", "myAccesses",
                    "changeAccess", "collectToken", "draw", "returnFeed")) {
                assertThat(process.output()).containsPattern("Direct call for company [^\n]*: " + call + "\\R");
            }
            assertNoRestCall(process);
        }

        /**
         * The warehouse keeps the first try waiting past the read timeout, so farm's second try runs beside it. Both
         * end once the warehouse goes on.
         */
        @Test
        void twoTriesAtOnceDrawOnce() throws Exception {
            // Set up in the process with the usual timeout. Feeding also collects the token
            Customer customer = newCustomer(process);
            customer.feed("1");
            Map<String, String> changes = new HashMap<>(route());
            changes.put("WAREHOUSE_READ_TIMEOUT", "5s");
            changes.putAll(WITHOUT_RECOVERY);

            try (Combined hasty = new Combined(changes)) {
                hasty.awaitReady();
                Customer there = customer.in(hasty);
                String key = UUID.randomUUID().toString();
                CompletableFuture<HttpResponse<String>> answer;
                try (Lock ignored = new Lock("select 1 from warehouse.stock_items where feed_type = '"
                        + customer.feedType() + "' for update")) {
                    answer = there.feedAsync("10", key);
                    await("two tries in the warehouse", () -> waitingForALock(WAREHOUSE) == 2
                            || answer.isDone());
                    assertThat(waitingForALock(WAREHOUSE)).as(hasty::output).isEqualTo(2);
                    assertThat(customer.issues()).hasSize(1);
                }

                // On a slow machine the second try can time out too. Then the user sends the same request again
                HttpResponse<String> response = answer.join();
                if (response.statusCode() != 200) {
                    assertThat(response.body()).contains("cannot be reached");
                    await("the feeding", () -> there.feedAsync("10", key).join().statusCode() == 200);
                    response = there.feedAsync("10", key).join();
                }

                assertThat(hasty.output()).contains("The feed warehouse did not answer within PT5S",
                        "Asking the feed warehouse again after no usable answer");
                assertRoute(hasty, customer);
                assertThat(waitingForALock(WAREHOUSE)).isZero();
                assertThat(customer.stock()).isEqualByComparingTo("89");
                assertThat(customer.issues()).hasSize(2);
                assertThat(customer.keys("draws.create")).hasSize(2);
                assertThat(customer.logs()).hasSize(2);
                Map<String, Object> log = customer.log(JSON.readTree(response.body()).get("id").asString());
                assertThat(log).containsEntry("amount", 10.0);
                assertBothSidesMatch(customer);
            }
        }

        private Map<String, String> route() {
            return Map.of(
                    "WAREHOUSE_DIRECT", "true",
                    "JAVA_TOOL_OPTIONS", "-Dhttp.proxyHost=localhost -Dhttp.proxyPort="
                            + keyServer.getAddress().getPort() + " -Dhttp.nonProxyHosts=");
        }

        /** The company's calls to the warehouse were direct, and no other. */
        private void assertRoute(Combined process, Customer customer) {
            assertThat(process.output()).contains("Direct call for company " + customer.companyId());
            assertNoRestCall(process);
        }

        private void assertNoRestCall(Combined process) {
            assertThat(process.output()).doesNotContain("Service call for company");
            // The keys, for the users' tokens, show that requests do come through the proxy
            assertThat(KEY_SERVER_REQUESTS).isNotEmpty().containsOnly("GET " + keyServerUrl() + "/certs");
        }
    }

    /**
     * What farm and the warehouse hold for the company agree: every feed log stands for what is left of its issue,
     * every issue without a log is returned in full, every draw and return of farm is known to the warehouse under its
     * key, none waits, and the stock is what the issues took.
     */
    private static void assertBothSidesMatch(Customer customer) {
        String company = customer.companyId();
        List<Map<String, Object>> farm = database().queryForList("select i.issue_id as id, i.kg as kg"
                + " from feed_logs l join feed_log_issues i on i.feed_log_id = l.id and i.tenant_id = l.tenant_id"
                + " where l.tenant_id = ? and l.amount = i.kg order by 1", company);
        assertThat(farm).hasSameSizeAs(customer.logs());
        assertThat(farm).isEqualTo(database().queryForList("select id, kg - returned_kg as kg"
                + " from warehouse.feed_issues where tenant_id = ? and kg > returned_kg order by 1", company));
        assertThat(database().queryForList("select id from feed_draws where tenant_id = ? and state = 'PENDING'"
                + " union all select id from feed_returns where tenant_id = ? and state = 'PENDING'", String.class,
                company, company)).as("pending").isEmpty();
        assertThat(database().queryForList("select warehouse_key from feed_draws where tenant_id = ?"
                + " and warehouse_key is not null union all select return_key from feed_returns where tenant_id = ?"
                + " order by 1", String.class, company, company))
                .isEqualTo(database().queryForList("select idem_key from warehouse.idempotency_keys"
                        + " where tenant_id = ? and operation like 'draws.%' order by 1", String.class, company));
        assertThat(customer.stock()).isEqualByComparingTo(new BigDecimal(100).subtract(database().queryForObject(
                "select coalesce(sum(kg - returned_kg), 0) from warehouse.feed_issues where tenant_id = ?",
                BigDecimal.class, company)));
    }

    /** A company that feeds from the warehouse, with a batch, its approved access and 100 kg of its own feed type. */
    private record Customer(User farm, String batchId, String feedType, String accessId) {

        String companyId() {
            return farm.companyId();
        }

        Customer in(Combined process) {
            return new Customer(farmOf(process, companyId()), batchId, feedType, accessId);
        }

        Map<String, Object> feeding(String kg) {
            return Map.of("batchId", batchId, "date", TODAY.toString(), "feedType", feedType, "amount",
                    new BigDecimal(kg), "time", "08:00");
        }

        JsonNode feed(String kg) throws Exception {
            return feed(kg, UUID.randomUUID().toString());
        }

        JsonNode feed(String kg, String key) throws Exception {
            return farm.send("POST", "/api/feed-logs", feeding(kg), key);
        }

        CompletableFuture<HttpResponse<String>> feedAsync(String kg, String key) {
            return HTTP.sendAsync(farm.request("POST", "/api/feed-logs", feeding(kg), key),
                    HttpResponse.BodyHandlers.ofString());
        }

        BigDecimal stock() {
            return database().queryForObject("select on_hand_kg from warehouse.stock_items where feed_type = ?",
                    BigDecimal.class, feedType);
        }

        List<Map<String, Object>> issues() {
            return database().queryForList("select * from warehouse.feed_issues where tenant_id = ?", companyId());
        }

        List<Map<String, Object>> logs() {
            return database().queryForList("select * from feed_logs where tenant_id = ?", companyId());
        }

        Map<String, Object> log(String id) {
            return database().queryForMap("select * from feed_logs where id = ?", id);
        }

        List<String> drawStates() {
            return database().queryForList("select state from feed_draws where tenant_id = ?", String.class,
                    companyId());
        }

        List<String> keys(String operation) {
            return database().queryForList("select idem_key from warehouse.idempotency_keys where tenant_id = ?"
                    + " and operation = ?", String.class, companyId(), operation);
        }
    }

    /** A signed-in user of one side: a manager at the farm, or the warehouse's operator. */
    private record User(int port, String companyId, String audience, String role) {

        JsonNode send(String method, String path, Object body) throws Exception {
            return send(method, path, body, UUID.randomUUID().toString());
        }

        JsonNode send(String method, String path, Object body, String key) throws Exception {
            HttpResponse<String> response = HTTP.send(request(method, path, body, key),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isBetween(200, 299);
            return JSON.readTree(response.body().isEmpty() ? "{}" : response.body());
        }

        String refusal(String method, String path, Object body) throws Exception {
            return refusal(method, path, body, UUID.randomUUID().toString());
        }

        String refusal(String method, String path, Object body, String key) throws Exception {
            HttpResponse<String> response = HTTP.send(request(method, path, body, key),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isBetween(400, 499);
            return response.body();
        }

        HttpRequest request(String method, String path, Object body, String key) {
            return CombinedStartTest.request(port, path)
                    .header("Authorization", "Bearer " + token(audience, role, companyId))
                    .header("Content-Type", "application/json").header("Idempotency-Key", key)
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                    .build();
        }
    }

    private static User farmOf(Combined process, String companyId) {
        return new User(process.apiPort, companyId, "account", "Manager");
    }

    private static String newCompany() {
        return "company-" + UUID.randomUUID();
    }

    private static Customer newCustomer(Combined process) throws Exception {
        User farm = farmOf(process, newCompany());
        User operator = new User(process.warehousePort, "operator", "aqua-grow-warehouse", "warehouse-admin");
        String feedType = "Feed " + UUID.randomUUID();
        String supplierId = operator.send("POST", "/api/operator/suppliers",
                Map.of("name", "Supplier", "feedTypes", List.of(feedType))).get("id").asString();
        String orderId = operator.send("POST", "/api/operator/orders", Map.of("supplierId", supplierId,
                "feedType", feedType, "quantity", 100, "pricePerKg", 1)).get("id").asString();
        operator.send("PUT", "/api/operator/orders/" + orderId + "/confirm", null);
        operator.send("PUT", "/api/operator/orders/" + orderId + "/receive", null);
        String itemId = database().queryForObject("select id from warehouse.stock_items where feed_type = ?",
                String.class, feedType);
        operator.send("PUT", "/api/operator/stock/" + itemId, Map.of("sellingPrice", 2));
        operator.send("POST", "/api/operator/companies", Map.of("companyId", farm.companyId(), "name", "Company"));
        operator.send("POST", "/api/operator/companies/" + farm.companyId() + "/switch-on", null);

        String batchId = farm.send("POST", "/api/batches", Map.of("name", "Batch")).get("id").asString();
        String accessId = farm.send("POST", "/api/feed-access", Map.of("batchId", batchId,
                "feedTypes", List.of(feedType), "expectedKgPerDay", 50, "validFrom", TODAY.toString(),
                "validTo", TODAY.plusDays(30).toString())).get("id").asString();
        operator.send("POST", "/api/operator/access-requests/" + accessId + "/approve", Map.of(
                "feedTypes", List.of(feedType), "maxKgPerDay", 50, "validFrom", TODAY.toString(),
                "validTo", TODAY.plusDays(30).toString()));
        return new Customer(farm, batchId, feedType, accessId);
    }

    /** What the statement locks, until this is closed. */
    private static final class Lock implements AutoCloseable {

        private final Connection connection;

        Lock(String sql) throws Exception {
            connection = DriverManager.getConnection(databaseUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }

        @Override
        public void close() throws Exception {
            connection.rollback();
            connection.close();
        }
    }

    /** How many sessions of the database user wait for a lock. */
    private static int waitingForALock(String user) {
        return database().queryForObject("select count(*) from pg_stat_activity"
                + " where usename = ? and wait_event_type = 'Lock'", Integer.class, user);
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        Instant deadline = Instant.now().plus(START_TIMEOUT);
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("Waiting for " + what).isBefore(deadline);
            Thread.sleep(100);
        }
    }

    /** The api's own process with both modules. Its output goes to a file. */
    private static final class Combined implements AutoCloseable {

        private final int apiPort;
        private final int warehousePort;
        private final int financePort;
        private final Path output;
        private final Process process;

        /** @param changes variables that differ from a complete set; an empty value leaves the variable out */
        Combined(Map<String, String> changes) throws IOException {
            List<Integer> ports = freePorts(3);
            apiPort = ports.get(0);
            warehousePort = ports.get(1);
            financePort = ports.get(2);
            output = Files.createTempFile(directory, "combined", ".log");

            ProcessBuilder builder = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx512m",
                    "-cp", System.getProperty("java.class.path"), "com.aquagrow.api.AquaGrowApiApplication")
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile());
            Map<String, String> environment = builder.environment();
            environment.clear();
            // Kept so that GitHub's runner can find and end this process after a cancelled run
            String tracking = System.getenv("RUNNER_TRACKING_ID");
            if (tracking != null) {
                environment.put("RUNNER_TRACKING_ID", tracking);
            }
            environment.putAll(settings());
            environment.putAll(changes);
            environment.values().removeIf(String::isEmpty);
            process = builder.start();
            // Also when the test run itself is cancelled
            Runtime.getRuntime().addShutdownHook(new Thread(process::destroyForcibly));
        }

        private Map<String, String> settings() {
            return Map.ofEntries(
                    Map.entry("AQUAGROW_MODULES", "warehouse,finance"),
                    // Production sets this for the api. The modules must not follow it
                    Map.entry("SPRING_CONFIG_LOCATION", "classpath:/"),
                    Map.entry("JWT_ISSUER_URI", ISSUER),
                    Map.entry("JWT_JWK_SET_URI", keyServerUrl() + "/certs"),
                    Map.entry("SERVER_PORT", String.valueOf(apiPort)),
                    Map.entry("SPRING_DATASOURCE_URL", databaseUrl()),
                    Map.entry("SPRING_DATASOURCE_USERNAME", API),
                    Map.entry("SPRING_DATASOURCE_PASSWORD", PASSWORD),
                    Map.entry("CORS_ALLOWED_ORIGINS", websiteOf(apiPort)),
                    Map.entry("WAREHOUSE_SERVER_PORT", String.valueOf(warehousePort)),
                    Map.entry("WAREHOUSE_SPRING_DATASOURCE_URL", databaseUrl()),
                    Map.entry("WAREHOUSE_SPRING_DATASOURCE_USERNAME", WAREHOUSE),
                    Map.entry("WAREHOUSE_SPRING_DATASOURCE_PASSWORD", PASSWORD),
                    Map.entry("WAREHOUSE_CORS_ALLOWED_ORIGINS", websiteOf(warehousePort)),
                    Map.entry("WAREHOUSE_OPERATOR_TENANT_ID", "operator"),
                    Map.entry("WAREHOUSE_TIME_ZONE", "Asia/Kolkata"),
                    Map.entry("FINANCE_SERVER_PORT", String.valueOf(financePort)),
                    Map.entry("FINANCE_SPRING_DATASOURCE_URL", databaseUrl()),
                    Map.entry("FINANCE_SPRING_DATASOURCE_USERNAME", FINANCE),
                    Map.entry("FINANCE_SPRING_DATASOURCE_PASSWORD", PASSWORD),
                    Map.entry("FINANCE_CORS_ALLOWED_ORIGINS", websiteOf(financePort)),
                    Map.entry("FINANCE_TIME_ZONE", "Asia/Kolkata"));
        }

        List<Integer> ports() {
            return List.of(apiPort, warehousePort, financePort);
        }

        /** The api starts last, so once it is ready all three are. */
        void awaitReady() throws Exception {
            Instant deadline = Instant.now().plus(START_TIMEOUT);
            while (process.isAlive() && Instant.now().isBefore(deadline)) {
                try {
                    if (CombinedStartTest.get(apiPort, "/actuator/health/readiness").statusCode() == 200) {
                        return;
                    }
                } catch (IOException e) {
                    // Not listening yet
                }
                Thread.sleep(500);
            }
            throw new IllegalStateException((process.isAlive() ? "Not ready in time" : "Ended with exit code "
                    + process.exitValue()) + ". Its output:\n" + output());
        }

        int exitCode(Duration timeout) throws InterruptedException {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("Still running. Its output:\n" + output());
            }
            return process.exitValue();
        }

        String output() {
            try {
                return Files.readString(output);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void close() {
            process.destroyForcibly().onExit().join();
        }
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        return HTTP.send(request(port, path).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static int get(int port, String path, String token) throws Exception {
        return HTTP.send(request(port, path).header("Authorization", "Bearer " + token).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static int preflight(int port, String origin) throws Exception {
        return HTTP.send(request(port, "/api/me").method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", origin).header("Access-Control-Request-Method", "GET").build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static HttpRequest.Builder request(int port, String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofMinutes(5));
    }

    private static String pathsOn(int port) throws Exception {
        HttpResponse<String> response = get(port, "/v3/api-docs");
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }

    private static String websiteOf(int port) {
        return "https://site-" + port + ".test";
    }

    private static String token(String audience, String role) {
        return token(audience, role, "tenant");
    }

    private static String token(String audience, String role, String companyId) {
        SignedJWT token = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).subject("user").audience(audience)
                        .expirationTime(Date.from(Instant.now().plus(Duration.ofMinutes(10))))
                        .claim("azp", "aqua-grow-warehouse")
                        .claim("tenant_id", companyId)
                        .claim("realm_access", Map.of("roles", List.of(role)))
                        .build());
        try {
            token.sign(new RSASSASigner(signingKey));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return token.serialize();
    }

    private static void serveSigningKey() throws Exception {
        signingKey = new RSAKeyGenerator(2048).keyID("test").generate();
        byte[] keys = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        keyServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        keyServer.createContext("/certs", exchange -> answer(exchange, 200, keys));
        keyServer.createContext("/", exchange -> answer(exchange, 404, new byte[] {'{', '}'}));
        keyServer.start();
    }

    private static void answer(HttpExchange exchange, int status, byte[] body) throws IOException {
        KEY_SERVER_REQUESTS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static String keyServerUrl() {
        return "http://localhost:" + keyServer.getAddress().getPort();
    }

    private static List<Integer> freePorts(int count) throws IOException {
        List<ServerSocket> sockets = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                sockets.add(new ServerSocket(0));
            }
            return sockets.stream().map(ServerSocket::getLocalPort).toList();
        } finally {
            for (ServerSocket socket : sockets) {
                socket.close();
            }
        }
    }

    /** As production has it: the api's user owns the database and is no superuser, and the scripts made the others. */
    private static void prepareDatabase() throws Exception {
        psql(POSTGRES.getUsername(), POSTGRES.getDatabaseName(),
                "-c", "CREATE ROLE " + API + " LOGIN CREATEROLE NOSUPERUSER PASSWORD '" + PASSWORD + "'",
                "-c", "CREATE DATABASE " + DB + " OWNER " + API);
        migrate(Path.of("src/main/resources"), API, "");
        psql(POSTGRES.getUsername(), DB, "-c", "REVOKE ALL ON SCHEMA public FROM PUBLIC");
        psql(API, DB, "-v", "finance_password=" + PASSWORD, "-f", "/tmp/finance.sql");
        psql(API, DB, "-v", "warehouse_password=" + PASSWORD, "-f", "/tmp/warehouse.sql");
        migrate(changelogOfTheSeparateService("finance"), FINANCE, "finance_");
        migrate(changelogOfTheSeparateService("warehouse"), WAREHOUSE, "warehouse_");
    }

    /**
     * A copy of the module's changelog at the paths it had as a separate service, which are the ones recorded in
     * production: db/changelog/..., with no folder for the module and no logicalFilePath.
     */
    private static Path changelogOfTheSeparateService(String module) throws IOException {
        Path source = Path.of("..", module, "src/main/resources", module);
        Path copy = directory.resolve(module);
        try (Stream<Path> files = Files.walk(source.resolve("db"))) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(source.relativize(file));
                Files.createDirectories(target.getParent());
                String xml = Files.readString(file);
                if (file.getParent().endsWith("changesets")) {
                    // Without it this copy and the module record different paths, and the start fails on a rerun
                    String released = "logicalFilePath=\"db/changelog/changesets/" + file.getFileName() + "\"";
                    assertThat(xml.contains(released)).as("%s needs %s", file, released).isTrue();
                }
                Files.writeString(target, xml
                        .replaceAll("\\s+logicalFilePath=\"[^\"]*\"", "")
                        .replace("file=\"" + module + "/db/", "file=\"db/"));
            }
        }
        return copy;
    }

    private static void migrate(Path resources, String user, String bookkeepingPrefix) throws Exception {
        try (Connection connection = DriverManager.getConnection(databaseUrl(), user, PASSWORD);
                DirectoryResourceAccessor accessor = new DirectoryResourceAccessor(resources.toAbsolutePath())) {
            Database database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setLiquibaseSchemaName("public");
            database.setDatabaseChangeLogTableName(bookkeepingPrefix + "databasechangelog");
            database.setDatabaseChangeLogLockTableName(bookkeepingPrefix + "databasechangeloglock");
            new Liquibase("db/changelog/db.changelog-master.xml", accessor, database)
                    .update(new Contexts(), new LabelExpression());
        }
    }

    private static List<Integer> changesetCounts() {
        return Stream.of(Map.entry(API, "databasechangelog"), Map.entry(FINANCE, "finance_databasechangelog"),
                        Map.entry(WAREHOUSE, "warehouse_databasechangelog"))
                .map(table -> new JdbcTemplate(new DriverManagerDataSource(databaseUrl(), table.getKey(), PASSWORD))
                        .queryForObject("select count(*) from public." + table.getValue(), Integer.class))
                .toList();
    }

    private static void psql(String user, String database, String... args) throws Exception {
        List<String> command = new ArrayList<>(
                List.of("psql", "-X", "-v", "ON_ERROR_STOP=1", "-U", user, "-d", database));
        command.addAll(List.of(args));
        ExecResult result = POSTGRES.execInContainer(command.toArray(String[]::new));
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    }

    /** As the superuser, who sees both sides. */
    private static JdbcTemplate database() {
        return new JdbcTemplate(new DriverManagerDataSource(databaseUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()));
    }

    private static String databaseUrl() {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + DB;
    }
}
