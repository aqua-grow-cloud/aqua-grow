package com.aquagrow.finance;

import com.aquagrow.finance.support.FarmDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** What {@code scripts/finance-db-user.sql} lets finance's user do in the api's database, and what not. */
class FinanceDatabaseUserTest {

    @Test
    void financeOwnsItsSchemaAndOnlyReadsTheTablesItCopies() throws Exception {
        try (FarmDatabase database = new FarmDatabase()) {
            JdbcTemplate finance = database.as(FarmDatabase.FINANCE);
            assertThat(finance.queryForObject(
                    "select nspowner::regrole::text from pg_namespace where nspname = 'finance'", String.class))
                    .isEqualTo(FarmDatabase.FINANCE);
            assertThat(finance.queryForObject("select count(*) from finance.expenses", Long.class)).isZero();
            assertThat(finance.queryForList("""
                    select table_name || ' ' || privilege_type from information_schema.table_privileges
                    where table_schema = 'public' and grantee = 'aquagrow_finance'
                      and table_name not like 'finance_databasechangelog%'""", String.class))
                    .containsExactlyInAnyOrder("expenditures SELECT", "employees SELECT", "salary_payments SELECT",
                            "batches SELECT");
        }
    }

    @Test
    void anEmptyPasswordIsRefused_asPostgresWouldMakeAUserThatCannotSignIn() throws Exception {
        try (FarmDatabase database = new FarmDatabase()) {
            assertThat(database.createFinanceUser("").getStderr()).contains("The finance user's password is missing");
        }
    }
}
