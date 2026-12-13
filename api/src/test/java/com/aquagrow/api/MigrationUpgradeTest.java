package com.aquagrow.api;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.DirectoryResourceAccessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;

/**
 * Builds the schema as the base branch has it, then applies this branch's changelog on top, as a deployment does.
 * {@code MIGRATION_BASE_DIR} is a copy of the base branch's {@code api/src/main/resources}; CI sets it on
 * pull requests.
 */
@EnabledIfEnvironmentVariable(named = "MIGRATION_BASE_DIR", matches = ".+")
class MigrationUpgradeTest {

    private static final String CHANGELOG = "db/changelog/db.changelog-master.xml";

    @Test
    void currentChangelogUpgradesTheBaseSchema() throws Exception {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:15-alpine")) {
            postgres.start();

            update(postgres, Path.of(System.getenv("MIGRATION_BASE_DIR")));
            update(postgres, Path.of("src/main/resources"));
        }
    }

    private static void update(PostgreSQLContainer postgres, Path resources) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                DirectoryResourceAccessor accessor = new DirectoryResourceAccessor(resources.toAbsolutePath())) {
            var database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            new Liquibase(CHANGELOG, accessor, database).update(new Contexts(), new LabelExpression());
        }
    }
}
