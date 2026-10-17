package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LateCondonationBatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LateCondonationBatchRepository extends JpaRepository<LateCondonationBatch, Long> {
    List<LateCondonationBatch> findByCycleIdOrderByIdAsc(Long cycleId);

    List<LateCondonationBatch> findByAuthorityEmployeeIdOrderByIdDesc(Long authorityEmployeeId);
}
