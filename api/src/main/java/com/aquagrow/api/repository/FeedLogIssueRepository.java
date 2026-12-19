package com.aquagrow.api.repository;

import com.aquagrow.api.model.FeedLogIssue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Every query names the tenant, so that it holds whether or not the tenant filter is on. */
@Repository
public interface FeedLogIssueRepository extends JpaRepository<FeedLogIssue, String> {

    List<FeedLogIssue> findByTenantIdAndFeedLogIdOrderByCreatedAtAscIdAsc(String tenantId, String feedLogId);

    Optional<FeedLogIssue> findByTenantIdAndIssueId(String tenantId, String issueId);

    boolean existsByTenantIdAndFeedLogId(String tenantId, String feedLogId);
}
