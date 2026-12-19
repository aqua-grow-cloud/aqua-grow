package com.aquagrow.warehouse;

import com.aquagrow.warehouse.support.PostgresTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** The warehouse shares the api's database, so it must stay inside its own schema. */
@PostgresTest
class SchemaTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void theChangelogAppliesAndCreatesTheWarehouseSchema() {
        assertThat(jdbc.queryForList("select schema_name from information_schema.schemata", String.class))
                .contains("warehouse");
        assertThat(jdbc.queryForList("select id from public.warehouse_databasechangelog", String.class))
                .contains("warehouse-01-schema");
    }

    /** Fails when a changeset forgets {@code schemaName="warehouse"}: public belongs to the api. */
    @Test
    void onlyLiquibasesBookkeepingIsInThePublicSchema() {
        assertThat(jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'", String.class))
                .containsExactlyInAnyOrder("warehouse_databasechangelog", "warehouse_databasechangeloglock");
    }
}
