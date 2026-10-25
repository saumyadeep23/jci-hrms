package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollMonthlyTdsComputation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PayrollMonthlyTdsComputationRepository extends JpaRepository<PayrollMonthlyTdsComputation, Long> {

    Optional<PayrollMonthlyTdsComputation> findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(
            Long payrollBatchId, Long employeeId, int batchRunVersion);

    /** Mirrors payrollMonthlyRecordRepository.deleteByBatch_Id: processBatch() wipes and rebuilds THIS run_version's snapshots every time it's (re)computed, same as payroll_monthly_records - only a genuine rerun (new run_version, via PayrollBatchCalculationAttempt) ever leaves a prior version's rows in place. */
    void deleteByPayrollBatch_IdAndBatchRunVersion(Long payrollBatchId, int batchRunVersion);
}
