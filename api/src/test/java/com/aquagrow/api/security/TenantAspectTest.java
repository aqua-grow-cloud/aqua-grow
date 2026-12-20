package com.aquagrow.api.security;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Without an open session, only the warehouse paths may go on unfiltered; anywhere else it fails as before. */
class TenantAspectTest {

    private final EntityManager entityManager = mock(EntityManager.class);
    private final TenantAspect aspect = new TenantAspect();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(aspect, "entityManager", entityManager);
        when(entityManager.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        // What the shared EntityManager does with no session bound
        when(entityManager.unwrap(any())).thenThrow(new IllegalStateException("No transactional EntityManager"));
        TenantContext.setTenantId("tenant-1");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void aWarehousePathWithoutASessionGoesOnUnfiltered() {
        request("/api/feed-access");

        assertThatCode(aspect::enableTenantFilter).doesNotThrowAnyException();
        verify(entityManager, never()).unwrap(any());
    }

    @Test
    void anyOtherPathWithoutASessionFailsAsBefore() {
        request("/api/ponds");

        assertThatThrownBy(aspect::enableTenantFilter).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aPathOnlyStartingLikeAWarehousePathIsNotOne() {
        request("/api/feed-access-other");

        assertThatThrownBy(aspect::enableTenantFilter).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aFeedLogWriteWithoutASessionGoesOnUnfiltered() {
        for (String[] write : new String[][]{{"POST", "/api/feed-logs"}, {"POST", "/api/feed-logs/bulk"},
                {"PUT", "/api/feed-logs/log-1"}, {"DELETE", "/api/feed-logs/log-1"}}) {
            request(write[0], write[1]);

            assertThatCode(aspect::enableTenantFilter).doesNotThrowAnyException();
        }
        verify(entityManager, never()).unwrap(any());
    }

    @Test
    void readingFeedLogsWithoutASessionFailsAsBefore() {
        for (String path : new String[]{"/api/feed-logs", "/api/feed-logs/batch/b-1",
                "/api/feed-logs/low-stock-alerts"}) {
            request("GET", path);

            assertThatThrownBy(aspect::enableTenantFilter).isInstanceOf(IllegalStateException.class);
        }
    }

    private static void request(String path) {
        request("GET", path);
    }

    private static void request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
