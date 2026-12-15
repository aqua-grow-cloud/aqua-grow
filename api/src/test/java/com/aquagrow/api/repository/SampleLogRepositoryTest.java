package com.aquagrow.api.repository;

import com.aquagrow.api.model.SampleLog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@TestPropertySource(locations = "classpath:application-test.properties")
class SampleLogRepositoryTest {

    @Autowired
    private SampleLogRepository repository;

    private SampleLog save(String batchId, String fishTypeId, double avg) {
        return repository.save(SampleLog.builder()
                .batchId(batchId).fishTypeId(fishTypeId).date(LocalDate.of(2026, 1, 1))
                .sampleCount(10).averageWeight(avg).tenantId("root-farm").build());
    }

    @Test
    void findByBatchIdAndFishTypeId_returnsOnlyThatBatchAndFishType() {
        save("active", "rc", 100.0);
        save("closed", "rc", 900.0);
        save("active", "phangus", 50.0);

        List<SampleLog> result = repository.findByBatchIdAndFishTypeId("active", "rc");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getAverageWeight()).isEqualTo(100.0);
    }

    @Test
    void findByFishTypeId_returnsThatFishTypeAcrossBatches() {
        save("active", "rc", 100.0);
        save("closed", "rc", 900.0);
        save("active", "phangus", 50.0);

        assertThat(repository.findByFishTypeId("rc")).hasSize(2);
    }
}
