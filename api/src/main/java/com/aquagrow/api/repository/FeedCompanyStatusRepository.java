package com.aquagrow.api.repository;

import com.aquagrow.api.model.FeedCompanyStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface FeedCompanyStatusRepository extends JpaRepository<FeedCompanyStatus, String> {

    /** A projection, so that it is always read from the database rather than the persistence context. */
    interface Snapshot {
        String getStatus();

        boolean isReachable();

        Instant getCheckedAt();
    }

    @Query("SELECT s.status AS status, s.reachable AS reachable, s.checkedAt AS checkedAt "
            + "FROM FeedCompanyStatus s WHERE s.tenantId = :tenantId")
    Optional<Snapshot> findSnapshot(@Param("tenantId") String tenantId);

    /**
     * Records a check. A null status keeps the last known one. One statement, so that two first checks of an
     * account cannot collide. Native, so the tenant filter does not apply: the tenant is part of the values and the
     * conflict key.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query(value = "INSERT INTO feed_company_statuses (id, tenant_id, company_id, status, reachable, checked_at) "
            + "VALUES (:id, :tenantId, :companyId, :status, :reachable, :checkedAt) "
            + "ON CONFLICT (tenant_id) DO UPDATE SET company_id = excluded.company_id, "
            + "status = COALESCE(excluded.status, feed_company_statuses.status), "
            + "reachable = excluded.reachable, checked_at = excluded.checked_at", nativeQuery = true)
    int record(@Param("id") String id, @Param("tenantId") String tenantId, @Param("companyId") String companyId,
               @Param("status") String status, @Param("reachable") boolean reachable,
               @Param("checkedAt") Instant checkedAt);
}
