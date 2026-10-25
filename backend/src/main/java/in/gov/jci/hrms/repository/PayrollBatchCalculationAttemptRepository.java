package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollBatchCalculationAttempt;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PayrollBatchCalculationAttemptRepository extends JpaRepository<PayrollBatchCalculationAttempt, Long> {

    boolean existsByPayrollBatch_IdAndStatusIn(Long payrollBatchId, List<PayrollBatchCalculationAttemptStatus> statuses);

    Optional<PayrollBatchCalculationAttempt> findByPayrollBatch_IdAndIdempotencyKey(Long payrollBatchId, String idempotencyKey);

    /** Abandoned-attempt sweep: a process that died between claim()'s commit and processBatch() ever running leaves a row stuck INITIATED/RUNNING forever otherwise. */
    List<PayrollBatchCalculationAttempt> findByStatusInAndInitiatedAtBefore(
            List<PayrollBatchCalculationAttemptStatus> statuses, Instant cutoff);
}
