package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.CalculationInProgressException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;

/** Certifies legacy figures for an unpaid batch. Never recalculates salary, TDS, leave or attendance. */
@Service
public class ImportedPayrollFinalisationService {
    private final PayrollBatchRepository batches;
    private final PayrollMonthlyRecordRepository records;
    private final PayrollBatchCalculationAttemptRepository attempts;
    private final EmployeeRepository employees;

    public ImportedPayrollFinalisationService(PayrollBatchRepository batches, PayrollMonthlyRecordRepository records,
                                              PayrollBatchCalculationAttemptRepository attempts, EmployeeRepository employees) {
        this.batches = batches; this.records = records; this.attempts = attempts; this.employees = employees;
    }

    @Transactional
    public PayrollBatch finalise(Long batchId, Long actorId, boolean certified, String remarks) {
        if (!certified) throw rule("Certify the imported figures and confirm that payment is still outstanding before finalising.");
        if (actorId == null) throw rule("An identified HR official is required to finalise imported payroll.");
        PayrollBatch batch = batches.lockForUpdate(batchId).orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));
        if (!batch.isHistoricalImport()) throw rule("This certification route is only for imported payroll batches.");
        if (batch.getPaymentStatus() != PayrollBatchPaymentStatus.PENDING || batch.getDisbursedAt() != null
                || batch.getStatus() == PayrollBatchStatus.DISBURSED)
            throw rule("This imported batch is already paid or has payment activity. It cannot be finalised again for payment.");
        if (batch.getStatus() != PayrollBatchStatus.CALCULATED || batch.getHrFinalizedAt() != null || batch.getFinanceApprovedAt() != null)
            throw rule("Imported payroll must be CALCULATED and awaiting its first HR finalisation.");
        if (attempts.existsByPayrollBatch_IdAndStatusIn(batchId,
                List.of(PayrollBatchCalculationAttemptStatus.INITIATED, PayrollBatchCalculationAttemptStatus.RUNNING)))
            throw new CalculationInProgressException("This batch has a calculation in progress. Finalisation is unavailable until it completes.");

        List<PayrollMonthlyRecord> imported = records.findByBatch_Id(batchId);
        if (imported.isEmpty()) throw rule("The imported batch has no salary records to certify.");
        BigDecimal gross = BigDecimal.ZERO, deductions = BigDecimal.ZERO, net = BigDecimal.ZERO;
        HashSet<Long> employeeIds = new HashSet<>();
        for (PayrollMonthlyRecord record : imported) {
            if (record.getEmployee() == null || !employeeIds.add(record.getEmployee().getId()))
                throw rule("The imported batch contains a missing or duplicate employee. Reconcile the import before finalising.");
            if (record.getGrossAmount() == null || record.getTotalDeductions() == null || record.getNetAmount() == null
                    || record.getGrossAmount().subtract(record.getTotalDeductions()).compareTo(record.getNetAmount()) != 0)
                throw rule("Imported gross, deductions and net pay do not reconcile for employee " + record.getEmpCode() + ".");
            gross = gross.add(record.getGrossAmount()); deductions = deductions.add(record.getTotalDeductions()); net = net.add(record.getNetAmount());
        }
        if (imported.size() != batch.getTotalEmployees() || gross.compareTo(batch.getTotalGross()) != 0
                || deductions.compareTo(batch.getTotalDeductions()) != 0 || net.compareTo(batch.getTotalNet()) != 0)
            throw rule("Imported employee counts or salary totals do not match the batch summary. Reconcile the import before finalising.");

        Employee actor = employees.findById(actorId).orElseThrow(() -> new MasterDataNotFoundException("HR official", actorId));
        String certification = "IMPORTED PAYROLL CERTIFIED: employee salary figures, deductions (including legacy TDS) and net pay reviewed; payment remains outstanding and has not already been made outside HRMS. Imported figures retained without recalculation.";
        String prior = batch.getHrRemarks();
        batch.setHrRemarks((prior == null || prior.isBlank() ? "" : prior + "\n") + certification
                + (remarks == null || remarks.isBlank() ? "" : "\nHR remarks: " + remarks.trim()));
        batch.setHrFinalizedBy(actor); batch.setHrFinalizedAt(Instant.now()); batch.setStatus(PayrollBatchStatus.HR_FINALIZED);
        return batch;
    }

    private static BusinessRuleViolationException rule(String message) { return new BusinessRuleViolationException(message); }
}
