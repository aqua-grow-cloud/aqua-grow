package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The company's warehouse status, cached in the database for a minute and kept when the warehouse is down. */
@PostgresTest
@Import({CompanyFeedStatusService.class, CompanyFeedStatusServiceTest.Config.class})
@TestPropertySource(properties = "warehouse.url=http://warehouse.test")
class CompanyFeedStatusServiceTest {

    @TestConfiguration
    @EnableConfigurationProperties(WarehouseProperties.class)
    static class Config {
    }

    @Autowired private CompanyFeedStatusService service;
    @Autowired private WarehouseProperties properties;
    @Autowired private JdbcTemplate jdbcTemplate;
    @MockitoBean private WarehouseClient warehouse;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE feed_company_statuses");
        TenantContext.setTenantId("branch-1");
        TenantContext.setParentTenantId("company-1");
        properties.setUrl("http://warehouse.test");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void anActiveCompanyIsSwitchedOnAndTheAnswerIsCachedForAMinute() {
        when(warehouse.me()).thenReturn("ACTIVE");

        assertThat(service.isSwitchedOn()).isTrue();
        assertThat(service.isSwitchedOn()).isTrue();

        verify(warehouse, times(1)).me();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT company_id FROM feed_company_statuses WHERE tenant_id = 'branch-1'", String.class))
                .isEqualTo("company-1");
    }

    @Test
    void aStaleAnswerIsAskedForAgain() {
        when(warehouse.me()).thenReturn("ENROLLED", "ACTIVE");
        assertThat(service.isSwitchedOn()).isFalse();

        ageTheCache();

        assertThat(service.isSwitchedOn()).isTrue();
        verify(warehouse, times(2)).me();
    }

    @Test
    void anUnreachableWarehouseKeepsTheCachedStatus() {
        when(warehouse.me()).thenReturn("ACTIVE").thenThrow(new WarehouseUnavailableException());
        assertThat(service.isSwitchedOn()).isTrue();
        ageTheCache();

        assertThat(service.isSwitchedOn()).isTrue();
        assertThat(service.current().reachable()).isFalse();
        assertThat(service.current().status()).isEqualTo("ACTIVE");
    }

    @Test
    void aCompanyNeverSeenIsNotSwitchedOnWhileTheWarehouseIsDown() {
        when(warehouse.me()).thenThrow(new WarehouseUnavailableException());

        assertThat(service.isSwitchedOn()).isFalse();
        // A failed check is not repeated on every request either
        assertThat(service.isSwitchedOn()).isFalse();
        verify(warehouse, times(1)).me();
    }

    @Test
    void aSuspendedCompanyIsNotSwitchedOn() {
        when(warehouse.me()).thenReturn("SUSPENDED");

        assertThat(service.isSwitchedOn()).isFalse();
    }

    @Test
    void eachAccountHasItsOwnCachedRow() {
        when(warehouse.me()).thenReturn("ACTIVE", "NOT_ENROLLED");
        assertThat(service.isSwitchedOn()).isTrue();

        TenantContext.clear();
        TenantContext.setTenantId("other-company");
        assertThat(service.isSwitchedOn()).isFalse();
        verify(warehouse, times(2)).me();
    }

    @Test
    void withoutAWarehouseNothingIsCalledOrStored() {
        properties.setUrl("");

        assertThat(service.isSwitchedOn()).isFalse();

        verify(warehouse, never()).me();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM feed_company_statuses", Integer.class))
                .isZero();
    }

    private void ageTheCache() {
        jdbcTemplate.update("UPDATE feed_company_statuses SET checked_at = checked_at - interval '61 seconds'");
    }
}
