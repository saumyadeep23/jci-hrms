package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SalaryTdsEntryRepository extends JpaRepository<SalaryTdsEntry, Long> {

    List<SalaryTdsEntry> findByPayrollBatch_IdAndBatchRunVersion(Long payrollBatchId, int batchRunVersion);

    Optional<SalaryTdsEntry> findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(
            Long payrollBatchId, Long employeeId, int batchRunVersion);

    long countByPayrollBatch_IdAndBatchRunVersionAndStatus(Long payrollBatchId, int batchRunVersion, SalaryTdsEntryStatus status);

    /**
     * Guards TdsService.override()/cancelOverride() AND backs the "employee statements show the
     * approved deduction consistently" rule: resolve the batch's CURRENT run_version first (never a
     * stale, superseded-by-rerun run), then look up the entry at that exact version. Deliberately the
     * same finder as the governed-workflow guard and the statement-display lookup - both need "is
     * there a live-run entry for this employee/batch," not a history scan.
     */
    Optional<SalaryTdsEntry> findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersionAndStatus(
            Long payrollBatchId, Long employeeId, int batchRunVersion, SalaryTdsEntryStatus status);
}
