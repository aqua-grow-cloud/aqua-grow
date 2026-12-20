package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.repository.FeedCompanyStatusRepository;
import com.aquagrow.api.security.TenantContext;
import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Whether the signed-in account's company feeds from the warehouse. The warehouse's answer is kept in the database
 * for {@code warehouse.status-cache-ttl}; when it cannot be reached the last answer stands, and an account it has
 * never answered for is not switched on. A failed check is not repeated until the cache time has passed either.
 * <p>
 * Not transactional: the warehouse is asked with no database transaction open. Call it outside one, from a path
 * listed in {@link WarehousePaths}; it refuses otherwise.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CompanyFeedStatusService {

    public static final String NOT_ENROLLED = "NOT_ENROLLED";
    public static final String ENROLLED = "ENROLLED";
    public static final String ACTIVE = "ACTIVE";
    public static final String SUSPENDED = "SUSPENDED";

    private final FeedCompanyStatusRepository statuses;
    private final WarehouseClient warehouse;
    private final WarehouseProperties properties;
    private final EntityManagerFactory entityManagerFactory;

    /**
     * @param status    the last known status, or null if the warehouse has never answered for this account
     * @param reachable whether the warehouse answered the last check
     */
    public record Status(String status, boolean reachable) {

        static final Status UNKNOWN = new Status(null, false);

        /** Feeding from the warehouse. A suspended company is back on its own stock. */
        public boolean switchedOn() {
            return ACTIVE.equals(status);
        }

        /** May ask for access: enrolled and not suspended. */
        public boolean mayRequest() {
            return ENROLLED.equals(status) || ACTIVE.equals(status);
        }
    }

    /** Keeps an answer the warehouse has just given, so that it shows before the cache time has passed. */
    public void remember(String status) {
        String tenantId = TenantContext.getTenantId();
        statuses.record(UUID.randomUUID().toString(), tenantId, TenantContext.getEffectiveFeedTenantId(), status, true,
                Instant.now());
    }

    public boolean isSwitchedOn() {
        return current().switchedOn();
    }

    public Status current() {
        String tenantId = TenantContext.getTenantId();
        if (!properties.isConfigured() || tenantId == null) {
            return Status.UNKNOWN;
        }
        WarehouseCalls.requireNoOpenSession(entityManagerFactory);
        Instant now = Instant.now();
        Optional<FeedCompanyStatusRepository.Snapshot> cached = statuses.findSnapshot(tenantId);
        if (cached.isPresent() && cached.get().getCheckedAt().plus(properties.getStatusCacheTtl()).isAfter(now)) {
            return new Status(cached.get().getStatus(), cached.get().isReachable());
        }
        String companyId = TenantContext.getEffectiveFeedTenantId();
        String answer;
        try {
            answer = warehouse.me();
        } catch (BusinessException e) {
            log.warn("The warehouse status of account {} could not be checked: {}", tenantId, e.getMessage());
            statuses.record(UUID.randomUUID().toString(), tenantId, companyId, null, false, now);
            return new Status(cached.map(FeedCompanyStatusRepository.Snapshot::getStatus).orElse(null), false);
        }
        statuses.record(UUID.randomUUID().toString(), tenantId, companyId, answer, true, now);
        return new Status(answer, true);
    }
}
