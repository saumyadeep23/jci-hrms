package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.ConfirmUnchangedTdsResponse;
import in.gov.jci.hrms.dto.SalaryTdsBatchEntryRow;
import in.gov.jci.hrms.dto.SalaryTdsEntriesResponse;
import in.gov.jci.hrms.dto.SalaryTdsEntryAuditResponse;
import in.gov.jci.hrms.dto.SalaryTdsEntryResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeFinancialYearId;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptStatus;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollMonthlyTdsComputation;
import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryAudit;
import in.gov.jci.hrms.entity.SalaryTdsEntryAuditActionType;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import in.gov.jci.hrms.entity.ViewEmployeeTaxYtdAggregate;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.CalculationInProgressException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyTdsComputationRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryAuditRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryRepository;
import in.gov.jci.hrms.repository.ViewEmployeeTaxYtdAggregateRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The Salary TDS Review maker/checker workflow. Every total-mutating method here acquires the
 * PayrollBatch lock FIRST (payrollBatchRepository.lockForUpdate) and rejects with
 * CalculationInProgressException while a calculation attempt is live - see RbacSecurity's own
 * per-target scope check (hasPermissionInScope, used at the controller) for per-employee
 * authorization; this service only applies {@link ScopedAccess} for the list/bulk surfaces that
 * need "every employee visible to me," not a single target.
 */
@Service
public class SalaryTdsEntryService {

    private static final int HEAD_TDS = 40;

    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    private final PayrollMonthlyHeadItemRepository payrollMonthlyHeadItemRepository;
    private final PayrollMonthlyTdsComputationRepository payrollMonthlyTdsComputationRepository;
    private final SalaryTdsEntryRepository salaryTdsEntryRepository;
    private final SalaryTdsEntryAuditRepository salaryTdsEntryAuditRepository;
    private final EmployeeRepository employeeRepository;
    private final ViewEmployeeTaxYtdAggregateRepository ytdAggregateRepository;
    private final PayrollBatchCalculationAttemptRepository payrollBatchCalculationAttemptRepository;
    private final RbacSecurity rbacSecurity;

    public SalaryTdsEntryService(PayrollBatchRepository payrollBatchRepository,
                                  PayrollMonthlyRecordRepository payrollMonthlyRecordRepository,
                                  PayrollMonthlyHeadItemRepository payrollMonthlyHeadItemRepository,
                                  PayrollMonthlyTdsComputationRepository payrollMonthlyTdsComputationRepository,
                                  SalaryTdsEntryRepository salaryTdsEntryRepository,
                                  SalaryTdsEntryAuditRepository salaryTdsEntryAuditRepository,
                                  EmployeeRepository employeeRepository,
                                  ViewEmployeeTaxYtdAggregateRepository ytdAggregateRepository,
                                  PayrollBatchCalculationAttemptRepository payrollBatchCalculationAttemptRepository,
                                  RbacSecurity rbacSecurity) {
        this.payrollBatchRepository = payrollBatchRepository;
        this.payrollMonthlyRecordRepository = payrollMonthlyRecordRepository;
        this.payrollMonthlyHeadItemRepository = payrollMonthlyHeadItemRepository;
        this.payrollMonthlyTdsComputationRepository = payrollMonthlyTdsComputationRepository;
        this.salaryTdsEntryRepository = salaryTdsEntryRepository;
        this.salaryTdsEntryAuditRepository = salaryTdsEntryAuditRepository;
        this.employeeRepository = employeeRepository;
        this.ytdAggregateRepository = ytdAggregateRepository;
        this.payrollBatchCalculationAttemptRepository = payrollBatchCalculationAttemptRepository;
        this.rbacSecurity = rbacSecurity;
    }

    @Transactional(readOnly = true)
    public SalaryTdsEntriesResponse listForBatch(Long batchId, ScopedAccess access) {
        PayrollBatch batch = findBatchOrThrow(batchId);
        List<PayrollMonthlyRecord> records = payrollMonthlyRecordRepository.findByBatch_Id(batchId);
        List<SalaryTdsBatchEntryRow> rows = new ArrayList<>();
        for (PayrollMonthlyRecord record : records) {
            Employee employee = record.getEmployee();
            if (!inScope(access, employee)) {
                continue;
            }
            Optional<SalaryTdsEntry> entry = salaryTdsEntryRepository
                    .findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(batchId, employee.getId(), batch.getRunVersion());
            rows.add(new SalaryTdsBatchEntryRow(employee.getId(), employee.getEmployeeCode(), employee.getFullName(),
                    entry.map(SalaryTdsEntryResponse::from).orElse(null)));
        }
        return new SalaryTdsEntriesResponse(batch.getId(), batch.getRunVersion(), batch.getStatus().name(), rows);
    }

    @Transactional
    public SalaryTdsEntryResponse prepare(Long batchId, Long employeeId, BigDecimal adjustedAmount, String reason, Long actorEmployeeId) {
        PayrollBatch batch = lockBatch(batchId);
        assertNoLiveAttempt(batchId);
        requireCalculated(batch);
        Employee actor = requireEmployee(actorEmployeeId);
        SalaryTdsEntry entry = prepareInternal(batch, employeeId, adjustedAmount, reason, actor);
        return SalaryTdsEntryResponse.from(entry);
    }

    @Transactional
    public ConfirmUnchangedTdsResponse confirmUnchangedForScope(Long batchId, ScopedAccess access, Long actorEmployeeId) {
        PayrollBatch batch = lockBatch(batchId);
        assertNoLiveAttempt(batchId);
        requireCalculated(batch);
        Employee actor = requireEmployee(actorEmployeeId);

        int confirmed = 0;
        int skipped = 0;
        for (PayrollMonthlyRecord record : payrollMonthlyRecordRepository.findByBatch_Id(batchId)) {
            Employee employee = record.getEmployee();
            if (!inScope(access, employee)) {
                continue;
            }
            boolean alreadyHasEntry = salaryTdsEntryRepository
                    .findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(batchId, employee.getId(), batch.getRunVersion())
                    .isPresent();
            if (alreadyHasEntry) {
                skipped++;
                continue;
            }
            prepareInternal(batch, employee.getId(), null, null, actor);
            confirmed++;
        }
        return new ConfirmUnchangedTdsResponse(confirmed, skipped);
    }

    /** Shared core for prepare() and confirmUnchangedForScope() - batch is already locked, liveness/status already checked by the caller. */
    private SalaryTdsEntry prepareInternal(PayrollBatch batch, Long employeeId, BigDecimal adjustedAmount, String reason, Employee actor) {
        Employee employee = requireEmployee(employeeId);
        PayrollMonthlyTdsComputation computation = payrollMonthlyTdsComputationRepository
                .findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(batch.getId(), employeeId, batch.getRunVersion())
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No TDS computation found for employee " + employeeId + " on this batch run - run calculate first"));

        BigDecimal calculatedTds = computation.getEngineCalculatedAmount();
        BigDecimal finalTds = adjustedAmount != null ? adjustedAmount : calculatedTds;
        String validatedReason = null;
        if (finalTds.compareTo(calculatedTds) != 0) {
            validatedReason = requireValidReason(reason);
        }

        Optional<ViewEmployeeTaxYtdAggregate> ytd = ytdAggregateRepository
                .findById(new EmployeeFinancialYearId(employeeId, computation.getFinancialYear()));
        BigDecimal cumulativeGross = ytd.map(ViewEmployeeTaxYtdAggregate::getTotalCumulativeGross).orElse(null);
        BigDecimal cumulativeTds = ytd.map(ViewEmployeeTaxYtdAggregate::getTotalCumulativeTdsPaid).orElse(null);

        Optional<SalaryTdsEntry> existing = salaryTdsEntryRepository
                .findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(batch.getId(), employeeId, batch.getRunVersion());

        if (existing.isPresent()) {
            SalaryTdsEntry entry = existing.get();
            if (entry.getStatus() == SalaryTdsEntryStatus.APPROVED) {
                throw new BusinessRuleViolationException(
                        "Entry for employee " + employeeId + " is already approved - reopen it before re-preparing");
            }
            BigDecimal oldFinal = entry.getFinalTds();
            entry.setFinalTds(finalTds);
            entry.setAdjustmentReason(validatedReason);
            entry.setPreparedBy(actor);
            entry.setPreparedAt(Instant.now());
            salaryTdsEntryAuditRepository.save(new SalaryTdsEntryAudit(entry, SalaryTdsEntryAuditActionType.RE_PREPARE,
                    actor, Instant.now(), oldFinal, finalTds, validatedReason));
            return entry;
        }

        SalaryTdsEntry entry = new SalaryTdsEntry(batch, batch.getRunVersion(), employee, computation.getFinancialYear(),
                computation.getPayrollMonth(), computation.getPayrollYear(), computation.getRegime(), computation.isDefaultRegime(),
                calculatedTds, finalTds, validatedReason, cumulativeGross, cumulativeTds, actor, Instant.now());
        salaryTdsEntryRepository.save(entry);
        salaryTdsEntryAuditRepository.save(new SalaryTdsEntryAudit(entry, SalaryTdsEntryAuditActionType.PREPARE,
                actor, Instant.now(), null, finalTds, validatedReason));
        return entry;
    }

    @Transactional
    public SalaryTdsEntryResponse approve(Long entryId, Long actorEmployeeId, Authentication authentication) {
        SalaryTdsEntry entry = findEntryOrThrow(entryId);
        requireInScope(authentication, "TDS_SALARY_APPROVE", entry.getEmployee().getId());
        PayrollBatch batch = lockBatch(entry.getPayrollBatch().getId());
        assertNoLiveAttempt(batch.getId());
        if (entry.getBatchRunVersion() != batch.getRunVersion()) {
            throw new BusinessRuleViolationException("This entry belongs to a superseded run - re-prepare against the current run first");
        }
        if (entry.getStatus() != SalaryTdsEntryStatus.PREPARED) {
            throw new BusinessRuleViolationException("Only a PREPARED entry can be approved");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        writeBackHeadAndTotals(batch, entry.getEmployee(), entry.getFinalTds());
        entry.setStatus(SalaryTdsEntryStatus.APPROVED);
        entry.setApprovedBy(actor);
        entry.setApprovedAt(Instant.now());
        salaryTdsEntryAuditRepository.save(new SalaryTdsEntryAudit(entry, SalaryTdsEntryAuditActionType.APPROVE,
                actor, Instant.now(), entry.getFinalTds(), entry.getFinalTds(), null));
        return SalaryTdsEntryResponse.from(entry);
    }

    @Transactional
    public SalaryTdsEntryResponse reopen(Long entryId, String reason, Long actorEmployeeId, Authentication authentication) {
        String validatedReason = requireValidReason(reason);
        SalaryTdsEntry entry = findEntryOrThrow(entryId);
        requireInScope(authentication, "TDS_SALARY_REOPEN", entry.getEmployee().getId());
        PayrollBatch batch = lockBatch(entry.getPayrollBatch().getId());
        assertNoLiveAttempt(batch.getId());
        if (entry.getStatus() != SalaryTdsEntryStatus.APPROVED) {
            throw new BusinessRuleViolationException("Only an APPROVED entry can be reopened");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        BigDecimal oldFinal = entry.getFinalTds();
        writeBackHeadAndTotals(batch, entry.getEmployee(), entry.getCalculatedTds());
        entry.setFinalTds(entry.getCalculatedTds());
        entry.setAdjustmentReason(null);
        entry.setStatus(SalaryTdsEntryStatus.PREPARED);
        entry.setApprovedBy(null);
        entry.setApprovedAt(null);
        salaryTdsEntryAuditRepository.save(new SalaryTdsEntryAudit(entry, SalaryTdsEntryAuditActionType.REOPEN,
                actor, Instant.now(), oldFinal, entry.getCalculatedTds(), validatedReason));
        return SalaryTdsEntryResponse.from(entry);
    }

    @Transactional(readOnly = true)
    public List<SalaryTdsEntryAuditResponse> auditHistory(Long entryId, Authentication authentication) {
        SalaryTdsEntry entry = findEntryOrThrow(entryId);
        requireInScope(authentication, "TDS_SALARY_VIEW", entry.getEmployee().getId());
        return salaryTdsEntryAuditRepository.findByEntry_IdOrderByCreatedAtDesc(entryId).stream()
                .map(SalaryTdsEntryAuditResponse::from).toList();
    }

    /** approve()/reopen()/auditHistory() only know the target employee after loading the entry - the same AccessDeniedException-from-service pattern used elsewhere in this codebase (e.g. AttendanceRegularizationService) for a decide-by-id action, rather than a @PreAuthorize SpEL that can't see the loaded entity yet. */
    private void requireInScope(Authentication authentication, String permissionCode, Long targetEmployeeId) {
        if (!rbacSecurity.hasPermissionInScope(authentication, permissionCode, targetEmployeeId)) {
            throw new AccessDeniedException("You are not authorised to act on this employee's Salary TDS entry");
        }
    }

    /**
     * Rewrites Head 40 (payroll_monthly_head_items is immutable-by-convention - no setter - so this
     * is delete-then-insert, same convention TdsService.override() already uses for
     * payroll_tax_overrides) and recomputes that record's and the batch's totals by the exact delta,
     * never a full resum. Called unconditionally on both approve() and reopen() - not only "if
     * different" - so a stale legacy-override figure left in Head 40 from before this run is always
     * overwritten to the governed amount.
     */
    private void writeBackHeadAndTotals(PayrollBatch batch, Employee employee, BigDecimal newTdsAmount) {
        PayrollMonthlyRecord record = payrollMonthlyRecordRepository.findByBatch_IdAndEmployee_Id(batch.getId(), employee.getId())
                .orElseThrow(() -> new BusinessRuleViolationException("No payroll record found for employee " + employee.getId() + " on this batch"));
        PayrollMonthlyHeadItem existingHeadItem = payrollMonthlyHeadItemRepository
                .findByRecord_TranIdAndHeadCount(record.getTranId(), HEAD_TDS).orElse(null);
        BigDecimal oldAmount = existingHeadItem != null ? existingHeadItem.getAmount() : BigDecimal.ZERO;
        BigDecimal delta = newTdsAmount.subtract(oldAmount);
        if (delta.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }

        payrollMonthlyHeadItemRepository.deleteByRecord_TranIdAndHeadCount(record.getTranId(), HEAD_TDS);
        payrollMonthlyHeadItemRepository.save(new PayrollMonthlyHeadItem(record, HEAD_TDS, newTdsAmount));

        record.setTotalDeductions(record.getTotalDeductions().add(delta));
        record.setNetAmount(record.getNetAmount().subtract(delta));

        batch.setTotalDeductions(batch.getTotalDeductions().add(delta));
        batch.setTotalNet(batch.getTotalNet().subtract(delta));
    }

    private boolean inScope(ScopedAccess access, Employee employee) {
        return switch (access) {
            case ScopedAccess.AllJci ignored -> true;
            case ScopedAccess.Offices offices -> employee.getRegionalOffice() != null
                    && offices.officeIds().contains(employee.getRegionalOffice().getId());
            case ScopedAccess.None ignored -> false;
        };
    }

    private void assertNoLiveAttempt(Long batchId) {
        if (payrollBatchCalculationAttemptRepository.existsByPayrollBatch_IdAndStatusIn(batchId,
                List.of(PayrollBatchCalculationAttemptStatus.INITIATED, PayrollBatchCalculationAttemptStatus.RUNNING))) {
            throw new CalculationInProgressException(
                    "Payroll batch " + batchId + " has a calculation in progress - try again once it completes");
        }
    }

    private void requireCalculated(PayrollBatch batch) {
        if (batch.getStatus() != PayrollBatchStatus.CALCULATED) {
            throw new BusinessRuleViolationException(
                    "Payroll batch " + batch.getId() + " must be CALCULATED before Salary TDS can be prepared/approved");
        }
    }

    private PayrollBatch lockBatch(Long batchId) {
        return payrollBatchRepository.lockForUpdate(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));
    }

    private PayrollBatch findBatchOrThrow(Long batchId) {
        return payrollBatchRepository.findById(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));
    }

    private Employee requireEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
    }

    private SalaryTdsEntry findEntryOrThrow(Long entryId) {
        return salaryTdsEntryRepository.findById(entryId)
                .orElseThrow(() -> new MasterDataNotFoundException("Salary TDS Entry", entryId));
    }

    private static String requireValidReason(String rawReason) {
        if (rawReason == null) {
            throw new BusinessRuleViolationException("reason is required");
        }
        String trimmed = rawReason.trim();
        if (trimmed.length() < 10) {
            throw new BusinessRuleViolationException("reason must be at least 10 characters after trimming whitespace");
        }
        return trimmed;
    }
}
