package com.aquagrow.api.repository;

import com.aquagrow.api.model.FeedDraw;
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
public interface FeedDrawRepository extends JpaRepository<FeedDraw, String> {

    Optional<FeedDraw> findByTenantIdAndIdemKey(String tenantId, String idemKey);

    /** Locks the row until the transaction ends. The tenant guard checks it as it is loaded. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM FeedDraw d WHERE d.tenantId = :tenantId AND d.id = :id")
    Optional<FeedDraw> lock(@Param("tenantId") String tenantId, @Param("id") String id);

    /** The log's oldest change in this state, if any. */
    Optional<FeedDraw> findFirstByTenantIdAndFeedLogIdAndStateOrderByCreatedAtAsc(String tenantId, String feedLogId,
                                                                             FeedDraw.DrawState state);

    /**
     * Draws of every farm still pending: those older than {@code cutoff}, and those api already decided to cancel.
     * Draws older than {@code oldest} are left out, as the warehouse no longer knows their key.
     */
    @Query("SELECT d FROM FeedDraw d WHERE d.state = com.aquagrow.api.model.FeedDraw.DrawState.PENDING "
            + "AND d.warehouseKey IS NOT NULL AND d.createdAt > :oldest "
            + "AND (d.createdAt < :cutoff OR d.cancelRequestedAt IS NOT NULL) ORDER BY d.createdAt")
    List<FeedDraw> findStuck(@Param("cutoff") Instant cutoff, @Param("oldest") Instant oldest);

    /** Draws of every farm pending for longer than the warehouse keeps keys, not flagged yet. */
    @Query("SELECT d FROM FeedDraw d WHERE d.state = com.aquagrow.api.model.FeedDraw.DrawState.PENDING "
            + "AND d.warehouseKey IS NOT NULL AND d.createdAt <= :oldest AND d.recoveryError IS NULL")
    List<FeedDraw> findExpiredUnflagged(@Param("oldest") Instant oldest);
}
