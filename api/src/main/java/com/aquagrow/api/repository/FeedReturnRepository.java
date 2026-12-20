package com.aquagrow.api.repository;

import com.aquagrow.api.model.FeedReturn;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Every query names the tenant, so that it holds whether or not the tenant filter is on, except the two that
 * {@code FeedDrawRecovery} runs for every farm.
 */
@Repository
public interface FeedReturnRepository extends JpaRepository<FeedReturn, String> {

    List<FeedReturn> findByTenantIdAndDrawIdOrderByCreatedAtAscIdAsc(String tenantId, String drawId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM FeedReturn r WHERE r.tenantId = :tenantId AND r.id = :id")
    Optional<FeedReturn> lock(@Param("tenantId") String tenantId, @Param("id") String id);

    /** The log's oldest change in this state, if any. */
    Optional<FeedReturn> findFirstByTenantIdAndFeedLogIdAndStateOrderByCreatedAtAsc(String tenantId, String feedLogId,
                                                                             FeedReturn.ReturnState state);

    /**
     * Returns of every farm still pending after {@code cutoff}. Those older than {@code oldest} are left out: the
     * warehouse no longer knows their key, so sending them again could give the feed back twice.
     */
    @Query("SELECT r FROM FeedReturn r WHERE r.state = com.aquagrow.api.model.FeedReturn.ReturnState.PENDING "
            + "AND r.createdAt < :cutoff AND r.createdAt > :oldest ORDER BY r.createdAt")
    List<FeedReturn> findStuck(@Param("cutoff") Instant cutoff, @Param("oldest") Instant oldest);

    /** Returns of every farm pending for longer than the warehouse keeps keys, not flagged yet. */
    @Query("SELECT r FROM FeedReturn r WHERE r.state = com.aquagrow.api.model.FeedReturn.ReturnState.PENDING "
            + "AND r.createdAt <= :oldest AND r.recoveryError IS NULL")
    List<FeedReturn> findExpiredUnflagged(@Param("oldest") Instant oldest);

    boolean existsByTenantIdAndIssueIdAndState(String tenantId, String issueId, FeedReturn.ReturnState state);
}
