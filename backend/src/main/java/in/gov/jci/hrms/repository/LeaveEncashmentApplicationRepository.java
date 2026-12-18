package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ApprovalStatus;
import in.gov.jci.hrms.entity.LeaveEncashmentApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;

public interface LeaveEncashmentApplicationRepository extends JpaRepository<LeaveEncashmentApplication, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from LeaveEncashmentApplication a where a.id=:id")
    java.util.Optional<LeaveEncashmentApplication> findForUpdate(@Param("id") Long id);

    List<LeaveEncashmentApplication> findByEmployeeId(Long employeeId);

    /** Eagerly loads employee + designation in one query - the admin review (Gate 1/Gate 2) queues render both for every row, and would otherwise lazy-load each per row. */
    @Query("SELECT a FROM LeaveEncashmentApplication a JOIN FETCH a.employee e JOIN FETCH e.designation "
            + "WHERE a.withdrawnAt IS NULL ORDER BY a.createdAt DESC")
    List<LeaveEncashmentApplication> findAllWithEmployeeAndDesignation();

    /** Finance-approved, not yet queued into any payroll run - PayrollRunService.compute() pulls all of these once per run rather than per employee. */
    List<LeaveEncashmentApplication> findByFinanceApprovalStatusAndPayrollRunIsNull(ApprovalStatus financeApprovalStatus);

    /** An arrear computed (checkForRetroactiveArrear()) but not yet queued into any payroll run for its own, separate disbursement. */
    List<LeaveEncashmentApplication> findByArrearSettledFalseAndArrearPayrollRunIsNull();

    List<LeaveEncashmentApplication> findByPayrollRunId(Long payrollRunId);

    List<LeaveEncashmentApplication> findByArrearPayrollRunId(Long payrollRunId);

    /**
     * Head 20 candidates for PayrollBatchComputationService.processBatch() - Finance-approved,
     * payroll-eligible, not yet locked by a finalized batch, and either unclaimed by any batch or
     * already claimed by THIS one (so a re-run of the same still-DRAFT batch picks its own
     * previously-tagged rows back up rather than treating them as newly eligible only via the "still
     * unclaimed" branch). The 25th-of-month finance-approval cutoff is NOT applied here - it's filtered
     * in PayrollBatchComputationService itself so that rule stays covered by plain Mockito unit tests
     * rather than needing a real database to exercise a JPQL date comparison.
     */
    @Query("SELECT a FROM LeaveEncashmentApplication a WHERE a.financeApprovalStatus = :status "
            + "AND a.payrollEligible = true AND a.payrollProcessed = false "
            + "AND (a.scheduledPayrollYear IS NULL OR EXISTS (SELECT b FROM PayrollBatch b WHERE b.id = :batchId AND b.salYear = a.scheduledPayrollYear AND b.salMonth = a.scheduledPayrollMonth)) "
            + "AND (a.payrollBatch IS NULL OR a.payrollBatch.id = :batchId)")
    List<LeaveEncashmentApplication> findEligibleForPayrollBatch(@Param("status") ApprovalStatus status,
                                                                   @Param("batchId") Long batchId);

    /** Rows this batch previously tagged (a prior processBatch() run) but hasn't locked yet - released back to unclaimed before re-tagging. */
    List<LeaveEncashmentApplication> findByPayrollBatch_IdAndPayrollProcessedFalse(Long batchId);

    /** Rows tagged to this batch, for finalizeBatch() to lock (is_payroll_processed = true). */
    List<LeaveEncashmentApplication> findByPayrollBatch_Id(Long batchId);

    /** Paid regular encashments selected by the actual payroll cycle, never approval date. */
    @Query(value = """
            SELECT a.* FROM leave_encashment_application a
            LEFT JOIN payroll_batches b ON b.id = a.payroll_batch_id
            LEFT JOIN payroll_runs r ON r.id = a.payroll_run_id
            WHERE a.employee_id = :employeeId
              AND a.application_type = 'REGULAR'
              AND a.hr_approval_status = 'APPROVED' AND a.finance_approval_status = 'APPROVED'
              AND a.is_payroll_processed = true AND a.withdrawn_at IS NULL AND a.reversed_at IS NULL
              AND (b.status = 'DISBURSED' OR (b.id IS NULL AND r.status = 'FINALIZED'))
              AND make_date(COALESCE(b.sal_year, r.cycle_year), COALESCE(b.sal_month, r.cycle_month), 1)
                  BETWEEN CAST(date_trunc('month', CAST(:from AS timestamptz) AT TIME ZONE 'Asia/Kolkata') AS date)
                  AND CAST(date_trunc('month', CAST(:to AS timestamptz) AT TIME ZONE 'Asia/Kolkata') AS date)
            """, nativeQuery = true)
    List<LeaveEncashmentApplication> findSettledInWindow(@Param("employeeId") Long employeeId,
                                                          @Param("from") Instant from, @Param("to") Instant to);

    /** Employee Claims & Bill Workspace's payment-ready inbox - every dual-approved encashment across all employees, not yet picked up by a payroll batch. */
    List<LeaveEncashmentApplication> findByPayrollEligibleTrueAndPayrollProcessedFalse();
}
