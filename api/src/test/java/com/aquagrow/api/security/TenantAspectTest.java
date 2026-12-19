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

    private static void request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
