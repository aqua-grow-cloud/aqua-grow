package com.aquagrow.api.repository;

import com.aquagrow.api.model.SampleLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface SampleLogRepository extends JpaRepository<SampleLog, String>, JpaSpecificationExecutor<SampleLog> {
    List<SampleLog> findByBatchId(String batchId);

    List<SampleLog> findByFishTypeId(String fishTypeId);

    List<SampleLog> findByBatchIdAndFishTypeId(String batchId, String fishTypeId);
}
