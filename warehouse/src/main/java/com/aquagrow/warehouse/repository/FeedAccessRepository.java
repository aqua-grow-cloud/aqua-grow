package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.FeedAccess;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface FeedAccessRepository extends JpaRepository<FeedAccess, String> {

    List<FeedAccess> findByStatus(AccessStatus status, Sort sort);

    List<FeedAccess> findByAccountIdAndBatchIdAndStatusIn(String accountId, String batchId,
                                                          Collection<AccessStatus> statuses);

    /** Those of the given accesses whose account has made a newer request, whatever its status, for the same batch. */
    @Query("""
            select a.id from FeedAccess a where a.id in :ids and exists (
                select 1 from FeedAccess b where b.tenantId = a.tenantId and b.accountId = a.accountId
                    and b.batchId = a.batchId and b.createdAt > a.createdAt)""")
    Set<String> findSuperseded(Collection<String> ids);
}
