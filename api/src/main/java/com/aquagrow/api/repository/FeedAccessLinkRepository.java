package com.aquagrow.api.repository;

import com.aquagrow.api.model.FeedAccessLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Every query names the tenant, so that it holds whether or not the tenant filter is on. The one exception is
 * {@link #findDueForClosing()}, which the close job runs for every farm.
 */
@Repository
public interface FeedAccessLinkRepository extends JpaRepository<FeedAccessLink, String> {

    Optional<FeedAccessLink> findByTenantIdAndRequestKey(String tenantId, String requestKey);

    /** Requests sent whose answer never arrived, oldest first. */
    List<FeedAccessLink> findByTenantIdAndAccessIdIsNullOrderByCreatedAt(String tenantId);

    List<FeedAccessLink> findByTenantIdAndBatchIdAndAccessIdIsNullOrderByCreatedAt(String tenantId, String batchId);

    List<FeedAccessLink> findByTenantIdAndAccessIdIn(String tenantId, List<String> accessIds);

    List<FeedAccessLink> findByTenantIdAndBatchIdAndClosedAtIsNull(String tenantId, String batchId);

    /** The batch's latest request that the warehouse has answered: the one to draw on. */
    Optional<FeedAccessLink> findFirstByTenantIdAndBatchIdAndAccessIdIsNotNullOrderByCreatedAtDesc(
            String tenantId, String batchId);

    /** Links of every farm whose batch has finished and whose access is not closed yet. */
    @Query("SELECT l FROM FeedAccessLink l WHERE l.closeRequestedAt IS NOT NULL AND l.closedAt IS NULL "
            + "AND l.accessId IS NOT NULL ORDER BY l.closeRequestedAt")
    List<FeedAccessLink> findDueForClosing();

    /** Whether a token has been stored, and whether the access is closing or closed. */
    interface TokenState {
        String getFeedToken();

        Instant getCloseRequestedAt();

        Instant getClosedAt();
    }

    /** Read straight from the database, past anything the persistence context holds. */
    @Query("SELECT l.feedToken AS feedToken, l.closeRequestedAt AS closeRequestedAt, l.closedAt AS closedAt "
            + "FROM FeedAccessLink l WHERE l.id = :id")
    Optional<TokenState> findTokenState(@Param("id") String id);

    /**
     * Makes the caller the one who collects the token, unless there is a token already or another caller's claim
     * has not run out. Returns 1 if the claim was taken.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("UPDATE FeedAccessLink l SET l.tokenClaim = :claim, l.tokenClaimedUntil = :until "
            + "WHERE l.id = :id AND l.feedToken IS NULL AND l.closedAt IS NULL "
            + "AND (l.tokenClaimedUntil IS NULL OR l.tokenClaimedUntil < :now)")
    int claimToken(@Param("id") String id, @Param("claim") String claim, @Param("now") Instant now,
                   @Param("until") Instant until);

    /** Stores the token only if the caller's claim still stands. Returns 1 if it was stored. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("UPDATE FeedAccessLink l SET l.feedToken = :token, l.tokenClaim = NULL, l.tokenClaimedUntil = NULL "
            + "WHERE l.id = :id AND l.tokenClaim = :claim AND l.closedAt IS NULL")
    int storeToken(@Param("id") String id, @Param("claim") String claim, @Param("token") String token);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("UPDATE FeedAccessLink l SET l.tokenClaim = NULL, l.tokenClaimedUntil = NULL "
            + "WHERE l.id = :id AND l.tokenClaim = :claim")
    int releaseClaim(@Param("id") String id, @Param("claim") String claim);
}
