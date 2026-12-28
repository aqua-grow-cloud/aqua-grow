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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code scripts/warehouse-copy.sql}, run with psql as the runbook says, on a database that holds both the api's
 * schema and the warehouse's, each built by its own changelog.
 */
class WarehouseCopyScriptTest {

    private static final String OPERATOR = "operator-tenant";
    private static final String OTHER = "other-tenant";
    private static final String SCRIPT = "/tmp/warehouse-copy.sql";

    private static PostgreSQLContainer postgres;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void start() throws Exception {
        postgres = new PostgreSQLContainer("postgres:15-alpine")
                .withTmpFs(Map.of("/var/lib/postgresql/data", "rw"))
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../scripts/warehouse-copy.sql")), SCRIPT);
        postgres.start();
        update(Path.of("../api/src/main/resources"), "db/changelog/db.changelog-master.xml", null);
        update(Path.of("src/main/resources"), "warehouse/db/changelog/db.changelog-master.xml", "warehouse_");
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    }

    @AfterAll
    static void stop() {
        postgres.stop();
    }

    /** Applies a service's changelog as the service does on start, with the warehouse's own bookkeeping tables. */
    private static void update(Path resources, String changelog, String bookkeepingPrefix) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                DirectoryResourceAccessor accessor = new DirectoryResourceAccessor(resources.toAbsolutePath())) {
            Database database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            if (bookkeepingPrefix != null) {
                database.setLiquibaseSchemaName("public");
                database.setDatabaseChangeLogTableName(bookkeepingPrefix + "databasechangelog");
                database.setDatabaseChangeLogLockTableName(bookkeepingPrefix + "databasechangeloglock");
            }
            new Liquibase(changelog, accessor, database)
                    .update(new Contexts(), new LabelExpression());
        }
    }

    @BeforeEach
    void empty() {
        jdbc.execute("truncate public.supplier_feed_types, public.suppliers, public.feed_orders, public.feed_stock");
        jdbc.execute("truncate warehouse.stock_movements, warehouse.company_prices, warehouse.stock_items, "
                + "warehouse.supplier_feed_types, warehouse.suppliers, warehouse.purchase_orders cascade");
    }

    // --- copying ---

    @Test
    void copiesTheOperatorsSuppliersWithTheirFeedTypes() {
        apiSupplier("s1", OPERATOR, "Feed Co", LocalDateTime.of(2026, 3, 1, 8, 0), "Grower 3mm", "Starter 1mm");
        jdbc.update("update public.suppliers set phone = '011', whatsapp_number = '27820000000', email = 'a@b.c', "
                + "address = '1 Road', external_id = 'ext-1', order_template = 'Hi {items}' where id = 's1'");

        assertThat(copy().getExitCode()).isZero();

        Map<String, Object> supplier = jdbc.queryForMap("select * from warehouse.suppliers where id = 's1'");
        assertThat(supplier).containsEntry("tenant_id", OPERATOR).containsEntry("name", "Feed Co")
                .containsEntry("phone", "011").containsEntry("whatsapp_number", "27820000000")
                .containsEntry("email", "a@b.c").containsEntry("address", "1 Road")
                .containsEntry("external_id", "ext-1").containsEntry("order_template", "Hi {items}")
                .containsEntry("version", 0L);
        assertThat(instant("select created_at from warehouse.suppliers where id = 's1'"))
                .isEqualTo(Instant.parse("2026-03-01T08:00:00Z"));
        assertThat(jdbc.queryForList(
                "select feed_type from warehouse.supplier_feed_types where supplier_id = 's1'", String.class))
                .containsExactlyInAnyOrder("Grower 3mm", "Starter 1mm");
    }

    @Test
    void copiesTheOperatorsOrdersAsTheyStand() {
        apiOrder("o1", OPERATOR, "s1", "Grower 3mm", 250.5, "RECEIVED", "PAID", LocalDateTime.of(2026, 3, 1, 8, 0));
        jdbc.update("update public.feed_orders set confirmation_date = ?, received_date = ?, notes = 'Gate 2' "
                + "where id = 'o1'", LocalDateTime.of(2026, 3, 2, 9, 30), LocalDateTime.of(2026, 3, 3, 23, 15));

        assertThat(copy().getExitCode()).isZero();

        Map<String, Object> order = jdbc.queryForMap("select * from warehouse.purchase_orders where id = 'o1'");
        assertThat(order).containsEntry("tenant_id", OPERATOR).containsEntry("supplier_id", "s1")
                .containsEntry("feed_type", "Grower 3mm").containsEntry("status", "RECEIVED")
                .containsEntry("payment_status", "PAID").containsEntry("price_per_kg", null)
                .containsEntry("notes", "Gate 2").containsEntry("version", 0L);
        assertThat((BigDecimal) order.get("quantity")).isEqualByComparingTo("250.5");
        assertThat(instant("select order_date from warehouse.purchase_orders where id = 'o1'"))
                .isEqualTo(Instant.parse("2026-03-01T08:00:00Z"));
        assertThat(instant("select confirmation_date from warehouse.purchase_orders where id = 'o1'"))
                .isEqualTo(Instant.parse("2026-03-02T09:30:00Z"));
        assertThat(instant("select received_date from warehouse.purchase_orders where id = 'o1'"))
                .isEqualTo(Instant.parse("2026-03-03T23:15:00Z"));
    }

    @Test
    void readsTheApisTimesInTheZoneGiven() {
        apiOrder("o1", OPERATOR, "s1", "Grower 3mm", 10, "PENDING", "UNPAID", LocalDateTime.of(2026, 3, 1, 8, 0));

        assertThat(copy("-v", "source_tz=Africa/Johannesburg").getExitCode()).isZero();

        assertThat(instant("select order_date from warehouse.purchase_orders where id = 'o1'"))
                .isEqualTo(Instant.parse("2026-03-01T06:00:00Z"));
    }

    @Test
    void copiesTheStockWithAnOpeningMovementAndNoSellingPrice() {
        apiStock("f1", OPERATOR, "Grower 3mm", 1200.125, 100, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));

        assertThat(copy().getExitCode()).isZero();

        Map<String, Object> item = jdbc.queryForMap("select * from warehouse.stock_items");
        assertThat(item).containsEntry("tenant_id", OPERATOR).containsEntry("feed_type", "Grower 3mm")
                .containsEntry("feed_key", "grower 3mm").containsEntry("selling_price", null)
                .containsEntry("version", 0L);
        assertThat((BigDecimal) item.get("on_hand_kg")).isEqualByComparingTo("1200.125");
        assertThat((BigDecimal) item.get("threshold")).isEqualByComparingTo("100");

        Map<String, Object> movement = jdbc.queryForMap("select * from warehouse.stock_movements");
        assertThat(movement).containsEntry("stock_item_id", item.get("id")).containsEntry("tenant_id", OPERATOR)
                .containsEntry("feed_type", "Grower 3mm").containsEntry("type", "ADJUSTMENT");
        assertThat((BigDecimal) movement.get("delta_kg")).isEqualByComparingTo("1200.125");
        assertThat((BigDecimal) movement.get("balance_kg")).isEqualByComparingTo("1200.125");
        assertThat((String) movement.get("reference")).isNotBlank();
    }

    @Test
    void anEmptyStockRowHasNoMovement() {
        apiStock("f1", OPERATOR, "Grower 3mm", 0, 100, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));

        assertThat(copy().getExitCode()).isZero();

        assertThat(count("warehouse.stock_items")).isEqualTo(1);
        assertThat(count("warehouse.stock_movements")).isZero();
    }

    @Test
    void feedTypesThatDifferOnlyInCaseOrSpacesBecomeOneItem() {
        apiStock("f1", OPERATOR, "Grower 3mm", 100, 50, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));
        apiStock("f2", OPERATOR, " grower 3MM ", 50.5, 80, "kg", LocalDateTime.of(2026, 3, 5, 8, 0));
        apiStock("f3", OPERATOR, "Starter 1mm", 10, 5, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));

        assertThat(copy().getExitCode()).isZero();

        assertThat(count("warehouse.stock_items")).isEqualTo(2);
        Map<String, Object> grower = jdbc.queryForMap(
                "select * from warehouse.stock_items where feed_key = 'grower 3mm'");
        // Spelled as the row updated first, trimmed; the larger threshold, so the warning comes no later than before
        assertThat(grower).containsEntry("feed_type", "Grower 3mm");
        assertThat((BigDecimal) grower.get("on_hand_kg")).isEqualByComparingTo("150.5");
        assertThat((BigDecimal) grower.get("threshold")).isEqualByComparingTo("80");
        assertThat(jdbc.queryForObject("select count(*) from warehouse.stock_movements where stock_item_id = ?",
                Long.class, grower.get("id"))).isEqualTo(1);
        assertThat(jdbc.queryForObject("select balance_kg from warehouse.stock_movements where stock_item_id = ?",
                BigDecimal.class, grower.get("id"))).isEqualByComparingTo("150.5");
    }

    @Test
    void copiesNothingOfOtherTenants() {
        apiSupplier("s2", OTHER, "Other Feed", LocalDateTime.of(2026, 3, 1, 8, 0), "Grower 3mm");
        apiOrder("o2", OTHER, "s2", "Grower 3mm", 10, "PENDING", "UNPAID", LocalDateTime.of(2026, 3, 1, 8, 0));
        apiStock("f2", OTHER, "Grower 3mm", 10, 1, "bags", LocalDateTime.of(2026, 3, 1, 8, 0));

        assertThat(copy().getExitCode()).isZero();

        assertThat(count("warehouse.suppliers")).isZero();
        assertThat(count("warehouse.supplier_feed_types")).isZero();
        assertThat(count("warehouse.purchase_orders")).isZero();
        assertThat(count("warehouse.stock_items")).isZero();
    }

    // --- running twice ---

    @Test
    void runningTwiceGivesTheSameRows() {
        seedOperator();

        assertThat(copy().getExitCode()).isZero();
        List<Long> first = counts();
        ExecResult second = copy();

        assertThat(second.getExitCode()).isZero();
        assertThat(counts()).isEqualTo(first);
        assertThat(first).containsExactly(1L, 2L, 2L, 2L, 2L);
    }

    @Test
    void aSecondRunAddsWhatIsNewAndLeavesWhatTheOperatorChanged() {
        seedOperator();
        assertThat(copy().getExitCode()).isZero();

        // The operator works in the warehouse ...
        jdbc.update("update warehouse.suppliers set name = 'Renamed', version = 1 where id = 's1'");
        jdbc.update("update warehouse.supplier_feed_types set feed_type = 'Changed' where supplier_id = 's1'");
        jdbc.update("update warehouse.purchase_orders set status = 'RECEIVED' where id = 'o1'");
        jdbc.update("update warehouse.stock_items set on_hand_kg = 7, selling_price = 12.50, version = 3 "
                + "where feed_key = 'grower 3mm'");
        // ... while the api's copies still change
        jdbc.update("update public.suppliers set name = 'Api name' where id = 's1'");
        jdbc.update("update public.feed_orders set status = 'CANCELLED' where id = 'o1'");
        jdbc.update("update public.feed_stock set current_stock = 999 where id = 'f1'");
        apiSupplier("s3", OPERATOR, "New Feed", LocalDateTime.of(2026, 4, 1, 8, 0), "Finisher 6mm");
        apiOrder("o3", OPERATOR, "s3", "Finisher 6mm", 30, "PENDING", "UNPAID", LocalDateTime.of(2026, 4, 1, 8, 0));
        apiStock("f3", OPERATOR, "Finisher 6mm", 40, 5, "kg", LocalDateTime.of(2026, 4, 1, 8, 0));

        assertThat(copy().getExitCode()).isZero();

        assertThat(jdbc.queryForObject("select name from warehouse.suppliers where id = 's1'", String.class))
                .isEqualTo("Renamed");
        assertThat(jdbc.queryForList(
                "select feed_type from warehouse.supplier_feed_types where supplier_id = 's1'", String.class))
                .containsOnly("Changed");
        assertThat(jdbc.queryForObject("select status from warehouse.purchase_orders where id = 'o1'", String.class))
                .isEqualTo("RECEIVED");
        Map<String, Object> grower = jdbc.queryForMap(
                "select * from warehouse.stock_items where feed_key = 'grower 3mm'");
        assertThat((BigDecimal) grower.get("on_hand_kg")).isEqualByComparingTo("7");
        assertThat((BigDecimal) grower.get("selling_price")).isEqualByComparingTo("12.50");
        assertThat(jdbc.queryForObject("select count(*) from warehouse.stock_movements where stock_item_id = ?",
                Long.class, grower.get("id"))).isEqualTo(1);

        assertThat(jdbc.queryForObject("select name from warehouse.suppliers where id = 's3'", String.class))
                .isEqualTo("New Feed");
        assertThat(jdbc.queryForList(
                "select feed_type from warehouse.supplier_feed_types where supplier_id = 's3'", String.class))
                .containsExactly("Finisher 6mm");
        assertThat(count("warehouse.purchase_orders")).isEqualTo(3);
        assertThat(jdbc.queryForObject("select on_hand_kg from warehouse.stock_items where feed_key = 'finisher 6mm'",
                BigDecimal.class)).isEqualByComparingTo("40");
    }

    @Test
    void stockTheOperatorAlreadyKeepsInTheWarehouseIsLeftAsItIs() {
        String id = "00000000-0000-0000-0000-000000000001";
        jdbc.update("insert into warehouse.stock_items (id, tenant_id, feed_type, feed_key, on_hand_kg, version) "
                + "values (?, ?, 'GROWER 3mm', 'grower 3mm', 5, 2)", id, OPERATOR);
        apiStock("f1", OPERATOR, "Grower 3mm", 100, 50, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));
        apiStock("f2", OPERATOR, "grower 3mm ", 20.25, 50, "kg", LocalDateTime.of(2026, 3, 2, 8, 0));
        apiStock("f3", OPERATOR, "Starter 1mm", 10, 5, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));

        ExecResult result = copy();

        assertThat(result.getExitCode()).isZero();
        assertThat(jdbc.queryForMap("select feed_type, on_hand_kg, version from warehouse.stock_items "
                + "where feed_key = 'grower 3mm'"))
                .containsEntry("feed_type", "GROWER 3mm").containsEntry("version", 2L);
        assertThat(jdbc.queryForObject("select on_hand_kg from warehouse.stock_items where feed_key = 'grower 3mm'",
                BigDecimal.class)).isEqualByComparingTo("5");
        assertThat(jdbc.queryForObject("select count(*) from warehouse.stock_movements m "
                + "join warehouse.stock_items i on i.id = m.stock_item_id where i.feed_key = 'grower 3mm'",
                Long.class)).isZero();
        // The skip is reported with the api's stock, which nobody has counted into the warehouse
        assertThat(result.getStdout() + result.getStderr())
                .contains("NOT COPIED")
                .containsPattern("Grower 3mm\\s*\\|\\s*120\\.250");
        assertThat(result.getStdout() + result.getStderr()).doesNotContainPattern("Starter 1mm\\s*\\|");
    }

    @Test
    void aRunThatSkipsNothingReportsNoSkippedStock() {
        apiStock("f1", OPERATOR, "Grower 3mm", 100, 50, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));

        ExecResult result = copy();

        assertThat(result.getExitCode()).isZero();
        assertThat(result.getStdout() + result.getStderr()).doesNotContain("NOT COPIED");
    }

    @Test
    void aSecondRunReportsTheStockItLeftAlone() {
        apiStock("f1", OPERATOR, "Grower 3mm", 100, 50, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));
        assertThat(copy().getExitCode()).isZero();

        ExecResult second = copy();

        assertThat(second.getExitCode()).isZero();
        assertThat(second.getStdout() + second.getStderr())
                .contains("NOT COPIED").containsPattern("Grower 3mm\\s*\\|\\s*100\\.000");
    }

    // --- stopping ---

    @Test
    void stopsAndCopiesNothingWhenAStockRowIsNotInKg() {
        seedOperator();
        apiStock("f9", OPERATOR, "Pellets", 3, 1, "bags", LocalDateTime.of(2026, 3, 1, 8, 0));

        ExecResult result = copy();

        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr()).contains("Pellets").contains("bags");
        assertThat(counts()).containsOnly(0L);
    }

    @Test
    void acceptsKgWrittenInAnyCase() {
        apiStock("f1", OPERATOR, "Grower 3mm", 10, 1, " KG", LocalDateTime.of(2026, 3, 1, 8, 0));

        assertThat(copy().getExitCode()).isZero();
        assertThat(count("warehouse.stock_items")).isEqualTo(1);
    }

    @Test
    void stopsAndCopiesNothingWhenAFeedTypesStockIsBelowZero() {
        seedOperator();
        apiStock("f9", OPERATOR, "Pellets", -3, 1, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));

        ExecResult result = copy();

        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr()).contains("Pellets");
        assertThat(counts()).containsOnly(0L);
    }

    @Test
    void stopsWithoutAnOperator() throws Exception {
        seedOperator();

        ExecResult result = psql();

        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr() + result.getStdout()).contains("operator");
        assertThat(counts()).containsOnly(0L);
    }

    // --- helpers ---

    /** Suppliers, supplier feed types, orders, stock items, stock movements in the warehouse. */
    private List<Long> counts() {
        List<Long> counts = new ArrayList<>();
        for (String table : List.of("warehouse.suppliers", "warehouse.supplier_feed_types",
                "warehouse.purchase_orders", "warehouse.stock_items", "warehouse.stock_movements")) {
            counts.add(count(table));
        }
        return counts;
    }

    private void seedOperator() {
        apiSupplier("s1", OPERATOR, "Feed Co", LocalDateTime.of(2026, 3, 1, 8, 0), "Grower 3mm", "Starter 1mm");
        apiOrder("o1", OPERATOR, "s1", "Grower 3mm", 250, "PENDING", "UNPAID", LocalDateTime.of(2026, 3, 1, 8, 0));
        apiOrder("o2", OPERATOR, "s1", "Starter 1mm", 100, "RECEIVED", "PAID", LocalDateTime.of(2026, 2, 1, 8, 0));
        apiStock("f1", OPERATOR, "Grower 3mm", 100, 50, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));
        apiStock("f2", OPERATOR, "Starter 1mm", 20, 5, "kg", LocalDateTime.of(2026, 3, 1, 8, 0));
    }

    private ExecResult copy(String... extra) {
        List<String> args = new ArrayList<>(List.of("-v", "operator=" + OPERATOR));
        args.addAll(List.of(extra));
        try {
            return psql(args.toArray(String[]::new));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ExecResult psql(String... vars) throws Exception {
        List<String> command = new ArrayList<>(List.of("psql", "-X", "-U", postgres.getUsername(), "-d",
                postgres.getDatabaseName()));
        command.addAll(List.of(vars));
        command.addAll(List.of("-f", SCRIPT));
        return postgres.execInContainer(command.toArray(String[]::new));
    }

    private void apiSupplier(String id, String tenant, String name, LocalDateTime createdAt, String... feedTypes) {
        jdbc.update("insert into public.suppliers (id, name, tenant_id, created_at, updated_at) values (?, ?, ?, ?, ?)",
                id, name, tenant, createdAt, createdAt);
        for (String feedType : feedTypes) {
            jdbc.update("insert into public.supplier_feed_types (supplier_id, feed_type) values (?, ?)", id, feedType);
        }
    }

    private void apiOrder(String id, String tenant, String supplierId, String feedType, double quantity,
                          String status, String paymentStatus, LocalDateTime orderDate) {
        jdbc.update("insert into public.feed_orders (id, feed_type, quantity, status, supplier_id, order_date, "
                        + "payment_status, tenant_id) values (?, ?, ?, ?, ?, ?, ?, ?)",
                id, feedType, quantity, status, supplierId, orderDate, paymentStatus, tenant);
    }

    private void apiStock(String id, String tenant, String feedType, double currentStock, double threshold,
                          String unit, LocalDateTime lastUpdated) {
        jdbc.update("insert into public.feed_stock (id, feed_type, current_stock, threshold, unit, last_updated, "
                        + "tenant_id) values (?, ?, ?, ?, ?, ?, ?)",
                id, feedType, currentStock, threshold, unit, lastUpdated, tenant);
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    private Instant instant(String sql) {
        return jdbc.queryForObject(sql, Timestamp.class).toInstant();
    }
}
