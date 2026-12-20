package com.aquagrow.api.repository;

import com.aquagrow.api.model.FeedLogIssue;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Every query names the tenant, so that it holds whether or not the tenant filter is on. */
@Repository
public interface FeedLogIssueRepository extends JpaRepository<FeedLogIssue, String> {

    List<FeedLogIssue> findByTenantIdAndFeedLogIdOrderByCreatedAtAscIdAsc(String tenantId, String feedLogId);

    Optional<FeedLogIssue> findByTenantIdAndIssueId(String tenantId, String issueId);

    boolean existsByTenantIdAndFeedLogId(String tenantId, String feedLogId);

    /** The issues the log still owes the warehouse, locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM FeedLogIssue l WHERE l.tenantId = :tenantId AND l.feedLogId = :feedLogId "
            + "AND l.giveBack = true ORDER BY l.createdAt, l.id")
    List<FeedLogIssue> lockOwed(@Param("tenantId") String tenantId, @Param("feedLogId") String feedLogId);

    /** Locks the issue's link until the transaction ends. @return its id, or empty when there is none */
    @Query(value = "SELECT id FROM feed_log_issues WHERE tenant_id = :tenantId AND issue_id = :issueId FOR UPDATE",
            nativeQuery = true)
    Optional<String> lockByIssue(@Param("tenantId") String tenantId, @Param("issueId") String issueId);
}
