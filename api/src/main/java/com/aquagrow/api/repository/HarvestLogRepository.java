package com.aquagrow.api.repository;

import com.aquagrow.api.model.HarvestLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface HarvestLogRepository extends JpaRepository<HarvestLog, String> {
    List<HarvestLog> findByBatchId(String batchId);

    List<HarvestLog> findByTenantId(String tenantId);

    Optional<HarvestLog> findByIdAndTenantId(String id, String tenantId);
}
