package com.aquagrow.finance;

import com.aquagrow.finance.support.PostgresTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Finance shares the api's database, so it must stay inside its own schema. */
@PostgresTest
class SchemaTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void theChangelogAppliesAndCreatesTheFinanceSchema() {
        assertThat(jdbc.queryForList("select schema_name from information_schema.schemata", String.class))
                .contains("finance");
        assertThat(jdbc.queryForList("select id from public.finance_databasechangelog", String.class))
                .contains("finance-01-schema");
    }

    /** Fails when a changeset forgets {@code schemaName="finance"}: public belongs to the api. */
    @Test
    void onlyLiquibasesBookkeepingIsInThePublicSchema() {
        assertThat(jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'", String.class))
                .containsExactlyInAnyOrder("finance_databasechangelog", "finance_databasechangeloglock");
    }
}
