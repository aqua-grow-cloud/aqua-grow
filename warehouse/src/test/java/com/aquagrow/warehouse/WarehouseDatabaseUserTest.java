package com.aquagrow.warehouse;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.DirectoryResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The runbook's database setup, as production has it: the api's user owns the database and its tables and is no
 * superuser. {@code scripts/warehouse-db-user.sql}, run as that user, must let the warehouse's user start the
 * warehouse (its changelog) and run {@code scripts/warehouse-copy.sql}.
 */
class WarehouseDatabaseUserTest {

    private static final String DB = "aquagrow";
    private static final String API_USER = "aquagrow_api";
    private static final String WAREHOUSE_USER = "aquagrow_warehouse";
    private static final String PASSWORD = "secret";

    private static PostgreSQLContainer postgres;

    @BeforeAll
    static void start() throws Exception {
        postgres = new PostgreSQLContainer("postgres:15-alpine")
                .withTmpFs(Map.of("/var/lib/postgresql/data", "rw"))
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../scripts/warehouse-db-user.sql")),
                        "/tmp/warehouse-db-user.sql")
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../scripts/warehouse-copy.sql")),
                        "/tmp/warehouse-copy.sql");
        postgres.start();
        // The api's user: owns the database, may create roles, is no superuser
        superuser("CREATE ROLE " + API_USER + " LOGIN CREATEROLE NOSUPERUSER PASSWORD '" + PASSWORD + "'");
        superuser("CREATE DATABASE " + DB + " OWNER " + API_USER);
        update(Path.of("../api/src/main/resources"), "db/changelog/db.changelog-master.xml", API_USER, false);
        // As in production: not every role may use the schema public, so the script has to grant it
        ExecResult revoke = postgres.execInContainer("psql", "-X", "-v", "ON_ERROR_STOP=1", "-U",
                postgres.getUsername(), "-d", DB, "-c", "REVOKE ALL ON SCHEMA public FROM PUBLIC");
        assertThat(revoke.getExitCode()).as(revoke.getStderr()).isZero();
    }

    @AfterAll
    static void stop() {
        postgres.stop();
    }

    @Test
    void theWarehouseUserStartsTheWarehouseAndRunsTheCopy() throws Exception {
        ExecResult setup = psql(API_USER, "-v", "warehouse_password=" + PASSWORD, "-f", "/tmp/warehouse-db-user.sql");
        assertThat(setup.getExitCode()).as(setup.getStderr()).isZero();

        update(Path.of("src/main/resources"), "warehouse/db/changelog/db.changelog-master.xml", WAREHOUSE_USER, true);

        JdbcTemplate api = jdbc(API_USER);
        api.update("insert into suppliers (id, name, tenant_id) values ('s1', 'Feed Co', 'op')");
        api.update("insert into supplier_feed_types (supplier_id, feed_type) values ('s1', 'Grower 3mm')");
        api.update("insert into feed_orders (id, feed_type, quantity, status, supplier_id, order_date, "
                + "payment_status, tenant_id) values ('o1', 'Grower 3mm', 10, 'PENDING', 's1', now(), 'UNPAID', 'op')");
        api.update("insert into feed_stock (id, feed_type, current_stock, threshold, unit, tenant_id) "
                + "values ('f1', 'Grower 3mm', 100, 10, 'kg', 'op')");

        ExecResult copy = psql(WAREHOUSE_USER, "-v", "operator=op", "-f", "/tmp/warehouse-copy.sql");
        assertThat(copy.getExitCode()).as(copy.getStderr()).isZero();

        JdbcTemplate warehouse = jdbc(WAREHOUSE_USER);
        assertThat(warehouse.queryForObject("select count(*) from warehouse.suppliers", Long.class)).isEqualTo(1);
        assertThat(warehouse.queryForObject("select count(*) from warehouse.purchase_orders", Long.class)).isEqualTo(1);
        assertThat(warehouse.queryForObject("select count(*) from warehouse.stock_items", Long.class)).isEqualTo(1);
        // The warehouse owns its schema; the api's tables are only read
        assertThat(warehouse.queryForObject(
                "select nspowner::regrole::text from pg_namespace where nspname = 'warehouse'", String.class))
                .isEqualTo(WAREHOUSE_USER);
        assertThat(warehouse.queryForObject("select has_table_privilege('public.feed_stock', 'UPDATE')",
                Boolean.class)).isFalse();
    }

    private static void superuser(String sql) throws Exception {
        ExecResult result = postgres.execInContainer("psql", "-X", "-v", "ON_ERROR_STOP=1", "-U",
                postgres.getUsername(), "-d", postgres.getDatabaseName(), "-c", sql);
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    }

    private static ExecResult psql(String user, String... args) throws Exception {
        java.util.List<String> command = new java.util.ArrayList<>(java.util.List.of("psql", "-X", "-U", user, "-d", DB));
        command.addAll(java.util.List.of(args));
        return postgres.execInContainer(command.toArray(String[]::new));
    }

    private static String url() {
        return "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + DB;
    }

    private static JdbcTemplate jdbc(String user) {
        return new JdbcTemplate(new DriverManagerDataSource(url(), user, PASSWORD));
    }

    private static void update(Path resources, String changelog, String user, boolean warehouse) throws Exception {
        try (Connection connection = DriverManager.getConnection(url(), user, PASSWORD);
                DirectoryResourceAccessor accessor = new DirectoryResourceAccessor(resources.toAbsolutePath())) {
            Database database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            if (warehouse) {
                database.setLiquibaseSchemaName("public");
                database.setDatabaseChangeLogTableName("warehouse_databasechangelog");
                database.setDatabaseChangeLogLockTableName("warehouse_databasechangeloglock");
            }
            new Liquibase(changelog, accessor, database)
                    .update(new Contexts(), new LabelExpression());
        }
    }
}
