package com.aquagrow.finance.support;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.DirectoryResourceAccessor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A database set up as in production: the api's user owns it and is no superuser, {@code scripts/finance-db-user.sql} made
 * finance's user, and each changelog ran as its own service's user.
 */
public final class FarmDatabase implements AutoCloseable {

    public static final String API = "aquagrow_api";
    public static final String FINANCE = "aquagrow_finance";
    private static final String NAME = "aquagrow";
    private static final String PASSWORD = "secret";

    private final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:15-alpine")
            .withTmpFs(Map.of("/var/lib/postgresql/data", "rw"))
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../scripts/finance-db-user.sql")), "/tmp/user.sql")
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../scripts/finance-copy.sql")), "/tmp/copy.sql");

    public FarmDatabase() throws Exception {
        postgres.start();
        String superuser = postgres.getUsername();
        succeed(psql(superuser, postgres.getDatabaseName(), "-v", "ON_ERROR_STOP=1",
                "-c", "CREATE ROLE " + API + " LOGIN CREATEROLE NOSUPERUSER PASSWORD '" + PASSWORD + "'",
                "-c", "CREATE DATABASE " + NAME + " OWNER " + API));
        update(Path.of("../api/src/main/resources"), "db/changelog/db.changelog-master.xml", API, null);
        // As in production: not every role may use the schema public, so the script has to grant it
        succeed(psql(superuser, NAME, "-v", "ON_ERROR_STOP=1", "-c", "REVOKE ALL ON SCHEMA public FROM PUBLIC"));
        succeed(createFinanceUser(PASSWORD));
        update(Path.of("src/main/resources"), "finance/db/changelog/db.changelog-master.xml", FINANCE, "finance_");
    }

    public JdbcTemplate as(String user) {
        return new JdbcTemplate(new DriverManagerDataSource(url(), user, PASSWORD));
    }

    /** Runs the script that makes finance's user, as the api's user. */
    public ExecResult createFinanceUser(String password) {
        return psql(API, NAME, "-v", "finance_password=" + password, "-f", "/tmp/user.sql");
    }

    /** Runs the copy script as finance's user. */
    public ExecResult copy(String... args) {
        List<String> all = new ArrayList<>(List.of(args));
        all.addAll(List.of("-f", "/tmp/copy.sql"));
        return psql(FINANCE, NAME, all.toArray(String[]::new));
    }

    @Override
    public void close() {
        postgres.stop();
    }

    private ExecResult psql(String user, String database, String... args) {
        List<String> command = new ArrayList<>(List.of("psql", "-X", "-U", user, "-d", database));
        command.addAll(List.of(args));
        try {
            return postgres.execInContainer(command.toArray(String[]::new));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void succeed(ExecResult result) {
        if (result.getExitCode() != 0) {
            throw new IllegalStateException(result.getStderr());
        }
    }

    private String url() {
        return "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + NAME;
    }

    /** Applies a service's changelog as the service does on start. */
    private void update(Path resources, String changelog, String user, String bookkeepingPrefix) throws Exception {
        try (Connection connection = DriverManager.getConnection(url(), user, PASSWORD);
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
}
