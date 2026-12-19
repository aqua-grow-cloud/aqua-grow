package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.FeedAccess;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface FeedAccessRepository extends JpaRepository<FeedAccess, String> {

    List<FeedAccess> findByStatus(AccessStatus status, Sort sort);

    List<FeedAccess> findByAccountIdAndBatchIdAndStatusIn(String accountId, String batchId,
                                                          Collection<AccessStatus> statuses);
}
