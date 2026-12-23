package com.aquagrow.api.service;

import com.aquagrow.api.dto.BulkFeedLogRequest;
import com.aquagrow.api.exception.FeedingRoleRequiredException;
import com.aquagrow.api.model.FeedLog;
import com.aquagrow.api.repository.FeedLogRepository;
import com.aquagrow.api.repository.FeedStockRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FeedingRoleTest {

    private final WarehouseFeedingService warehouse = mock(WarehouseFeedingService.class);
    private FeedService service;

    @BeforeEach
    void setUp() {
        service = new FeedService(mock(FeedLogRepository.class), mock(FeedStockRepository.class),
                mock(EntityManager.class));
        service.setWarehouseFeeding(warehouse);
        when(warehouse.isSwitchedOn()).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void signInAs(String role) {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("u", "p", "ROLE_" + role));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Admin", "Manager", "manager", "pond-manager", "feeder"})
    void aFeedingRoleMayDraw(String role) {
        signInAs(role);
        FeedLog log = new FeedLog();

        service.createFeedLog(log, "k");

        verify(warehouse).create(log, "k");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Operator", "harvester"})
    void otherRolesMayNotDrawOrGiveBack(String role) {
        signInAs(role);
        FeedLog log = new FeedLog();
        BulkFeedLogRequest bulk = mock(BulkFeedLogRequest.class);

        assertThatThrownBy(() -> service.createFeedLog(log, "k")).isInstanceOf(FeedingRoleRequiredException.class);
        assertThatThrownBy(() -> service.createFeedLogsBulk(bulk, "k"))
                .isInstanceOf(FeedingRoleRequiredException.class);
        assertThatThrownBy(() -> service.updateFeedLog("1", log, "k"))
                .isInstanceOf(FeedingRoleRequiredException.class);
        assertThatThrownBy(() -> service.deleteFeedLog("1", "k")).isInstanceOf(FeedingRoleRequiredException.class);
    }

    @Test
    void nobodySignedInMayNotDraw() {
        assertThatThrownBy(() -> service.createFeedLog(new FeedLog(), "k"))
                .isInstanceOf(FeedingRoleRequiredException.class);
    }
}
