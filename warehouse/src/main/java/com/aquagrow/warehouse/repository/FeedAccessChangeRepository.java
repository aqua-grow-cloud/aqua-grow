package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.AccessChangeStatus;
import com.aquagrow.warehouse.model.FeedAccessChange;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FeedAccessChangeRepository extends JpaRepository<FeedAccessChange, String> {

    Optional<FeedAccessChange> findByAccessIdAndStatus(String accessId, AccessChangeStatus status);

    List<FeedAccessChange> findByAccessIdIn(Collection<String> accessIds);

    List<FeedAccessChange> findByStatus(AccessChangeStatus status, Sort sort);
}
