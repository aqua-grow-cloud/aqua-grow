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
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The api with warehouse and finance in one process, as production runs them: a process of its own, because the
 * settings come from environment variables, on a database that the separate services already filled.
 * <p>
 * One process serves every test that only reads from it. The test that stops it runs last.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CombinedStartTest {

    private static final String DB = "aquagrow";
    private static final String API = "aquagrow";
    private static final String WAREHOUSE = "aquagrow_warehouse";
    private static final String FINANCE = "aquagrow_finance";
    private static final String PASSWORD = "secret";
    private static final String ISSUER = "http://sso.test/realms/aqua-grow";
    /** Takes seconds on a quiet machine. Long, because CI shares a Mac that can be busy enough to need minutes. */
    private static final Duration START_TIMEOUT = Duration.ofMinutes(15);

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
                    Map.entry("JWT_JWK_SET_URI", "http://localhost:" + keyServer.getAddress().getPort() + "/certs"),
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

    private static String token(String audience, String role) throws JOSEException {
        SignedJWT token = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).subject("user").audience(audience)
                        .expirationTime(Date.from(Instant.now().plus(Duration.ofMinutes(10))))
                        .claim("azp", "aqua-grow-warehouse")
                        .claim("tenant_id", "tenant")
                        .claim("realm_access", Map.of("roles", List.of(role)))
                        .build());
        token.sign(new RSASSASigner(signingKey));
        return token.serialize();
    }

    private static void serveSigningKey() throws Exception {
        signingKey = new RSAKeyGenerator(2048).keyID("test").generate();
        byte[] keys = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        keyServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        keyServer.createContext("/certs", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, keys.length);
            exchange.getResponseBody().write(keys);
            exchange.close();
        });
        keyServer.start();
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

    private static String databaseUrl() {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + DB;
    }
}
