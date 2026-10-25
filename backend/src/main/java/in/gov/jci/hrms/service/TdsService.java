package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TdsMonthlyRowResponse;
import in.gov.jci.hrms.dto.TdsOverrideAuditResponse;
import in.gov.jci.hrms.dto.TdsOverrideRequest;
import in.gov.jci.hrms.dto.TdsOverrideResponse;
import in.gov.jci.hrms.dto.TdsYtdResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollTaxOverride;
import in.gov.jci.hrms.entity.PayrollTaxOverrideAudit;
import in.gov.jci.hrms.entity.PayrollTaxOverrideAuditActionType;
import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.GovernedTdsEntryLockedException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollTaxOverrideAuditRepository;
import in.gov.jci.hrms.repository.PayrollTaxOverrideRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Payroll Workspace TDS tab backend. Does NOT recompute Section 192 tax itself (see PayrollTdsEngine
 * for the real engine, invoked only from PayrollBatchComputationService during batch processing) -
 * this service only reports what was already posted (payroll_monthly_head_items, Head 40 - same
 * constant PayrollReportService uses) and records/lists Bill Section overrides
 * (payroll_tax_overrides), which until now had a full entity/repository but no writer or read API
 * anywhere in the codebase.
 */
@Service
@Transactional(readOnly = true)
public class TdsService {

    private static final int HEAD_TDS = 40;

    private final EmployeeRepository employeeRepository;
    private final PayrollMonthlyRecordRepository recordRepository;
    private final PayrollMonthlyHeadItemRepository headItemRepository;
    private final PayrollTaxOverrideRepository overrideRepository;
    private final PayrollTaxOverrideAuditRepository auditRepository;
    private final PayrollBatchRepository payrollBatchRepository;
    private final SalaryTdsEntryRepository salaryTdsEntryRepository;

    public TdsService(EmployeeRepository employeeRepository, PayrollMonthlyRecordRepository recordRepository,
                       PayrollMonthlyHeadItemRepository headItemRepository, PayrollTaxOverrideRepository overrideRepository,
                       PayrollTaxOverrideAuditRepository auditRepository, PayrollBatchRepository payrollBatchRepository,
                       SalaryTdsEntryRepository salaryTdsEntryRepository) {
        this.employeeRepository = employeeRepository;
        this.recordRepository = recordRepository;
        this.headItemRepository = headItemRepository;
        this.overrideRepository = overrideRepository;
        this.auditRepository = auditRepository;
        this.payrollBatchRepository = payrollBatchRepository;
        this.salaryTdsEntryRepository = salaryTdsEntryRepository;
    }

    /**
     * financialYear is "YYYY-YYYY" (e.g. "2026-2027", matching PayrollBatch.financialYear /
     * IncomingFundTransferService.financialYearFor()) - April startYear through March startYear+1.
     */
    public TdsYtdResponse monthlyBreakdown(Long employeeId, String financialYear) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
        int startYear = parseStartYear(financialYear);

        List<PayrollMonthlyRecord> records = recordRepository.findByEmployee_IdAndYearIn(employeeId, List.of(startYear, startYear + 1));
        Map<Integer, PayrollMonthlyRecord> byAbsoluteMonth = new java.util.HashMap<>();
        for (PayrollMonthlyRecord record : records) {
            int absoluteMonth = record.getYear() * 12 + record.getMonth();
            byAbsoluteMonth.put(absoluteMonth, record);
        }

        List<PayrollTaxOverride> overrides = overrideRepository.findByEmployee_IdAndFinancialYearOrderByCreatedAtDesc(employeeId, financialYear);
        Map<Integer, PayrollTaxOverride> overrideByAbsoluteMonth = new java.util.HashMap<>();
        for (PayrollTaxOverride override : overrides) {
            int absoluteMonth = override.getPayrollYear() * 12 + override.getPayrollMonth();
            // newest-first iteration order - first one seen per month is the latest override for that month.
            overrideByAbsoluteMonth.putIfAbsent(absoluteMonth, override);
        }

        List<TdsMonthlyRowResponse> months = new ArrayList<>();
        BigDecimal ytdTotal = BigDecimal.ZERO;
        for (int[] monthYear : fyMonthSequence(startYear)) {
            int month = monthYear[0];
            int year = monthYear[1];
            int absoluteMonth = year * 12 + month;
            PayrollMonthlyRecord record = byAbsoluteMonth.get(absoluteMonth);
            PayrollTaxOverride override = overrideByAbsoluteMonth.get(absoluteMonth);

            BigDecimal rawPosted = record != null ? headAmount(record, HEAD_TDS) : BigDecimal.ZERO;
            Optional<BigDecimal> governedApproved = record != null ? governedApprovedAmount(record) : Optional.empty();
            // A governed Salary TDS Review approval is authoritative over both the raw Head 40
            // figure AND any legacy Bill Section override for display - once a month is governed, a
            // new/changed legacy override can no longer even be created (see the guard in override()/
            // cancelOverride()), so any override row still present here necessarily predates
            // governance and is stale. In practice Head 40 is already kept in sync by approve()/
            // reopen()'s write-back, so this is a belt-and-suspenders consistency check, not a
            // correction of a routinely-stale figure.
            BigDecimal effectivePosted = governedApproved.orElseGet(() -> override != null ? override.getOverriddenAmount() : rawPosted);
            ytdTotal = ytdTotal.add(effectivePosted);

            // The row's own "posted" field stays the raw Head 40 figure (TdsMonthlyRowResponse's
            // existing, tested contract: "what's actually posted," distinct from the separately
            // exposed override fields below) - governedApproved never actually diverges from this in
            // practice, since approve() unconditionally keeps Head 40 in sync with it.
            months.add(new TdsMonthlyRowResponse(month, year, record != null, record != null ? record.getBatch().getStatus().name() : null,
                    rawPosted, override != null, override != null ? override.getCalculatedAmount() : null,
                    override != null ? override.getOverriddenAmount() : null, override != null ? override.getOverrideReason() : null));
        }

        return new TdsYtdResponse(employee.getId(), employee.getEmployeeCode(), employee.getFullName(), financialYear, months, ytdTotal);
    }

    public List<TdsOverrideResponse> overrideHistory(Long employeeId, String financialYear) {
        employeeRepository.findById(employeeId).orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
        return overrideRepository.findByEmployee_IdAndFinancialYearOrderByCreatedAtDesc(employeeId, financialYear)
                .stream().map(TdsOverrideResponse::from).toList();
    }

    /**
     * payroll_tax_overrides has a real UNIQUE (employee_id, payroll_year, payroll_month) constraint
     * (V69/B117) - at most one override row can ever exist for a given employee+month, and the entity
     * has no setters beyond its constructor, so a second override call for an already-overridden month
     * replaces that row (delete-then-insert) rather than appending a second one. This means
     * {@link #overrideHistory} shows the CURRENT override per month, not a full change log of every
     * correction ever made to that month - a real limitation of this table's own schema, not a gap in
     * this service. The full change log (CREATE/REPLACE/CANCEL, immutable) is
     * payroll_tax_override_audit (V245) - see {@link #auditHistory} - written here in the SAME
     * transaction as the live override write, so an override can never exist without a matching audit
     * entry, nor vice versa.
     */
    @Transactional
    public TdsOverrideResponse override(Long employeeId, TdsOverrideRequest request, String appliedByName) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
        String reason = requireValidReason(request.overrideReason());
        requireUngoverned(employeeId, request.payrollYear(), request.payrollMonth());

        PayrollTaxOverride existing = overrideRepository
                .findByEmployee_IdAndPayrollYearAndPayrollMonth(employeeId, request.payrollYear(), request.payrollMonth())
                .orElse(null);
        BigDecimal oldAmount = existing != null ? existing.getOverriddenAmount() : null;
        PayrollTaxOverrideAuditActionType actionType = existing != null
                ? PayrollTaxOverrideAuditActionType.REPLACE : PayrollTaxOverrideAuditActionType.CREATE;
        if (existing != null) {
            overrideRepository.delete(existing);
            overrideRepository.flush();
        }

        PayrollTaxOverride override = new PayrollTaxOverride(employee, request.financialYear(), request.payrollMonth(), request.payrollYear(),
                request.calculatedAmount(), request.overriddenAmount(), reason, appliedByName, request.scope());
        PayrollTaxOverride saved = overrideRepository.saveAndFlush(override);

        auditRepository.save(new PayrollTaxOverrideAudit(employee, request.financialYear(), request.payrollMonth(), request.payrollYear(),
                actionType, oldAmount, request.overriddenAmount(), reason, appliedByName));

        return TdsOverrideResponse.from(saved);
    }

    /** Reverts a month back to its posted/calculated amount by removing the current override, recording a CANCEL audit entry. Throws if there is no override to cancel. */
    @Transactional
    public void cancelOverride(Long employeeId, int payrollYear, int payrollMonth, String financialYear, String overrideReason, String actorName) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
        String reason = requireValidReason(overrideReason);
        requireUngoverned(employeeId, payrollYear, payrollMonth);

        PayrollTaxOverride existing = overrideRepository
                .findByEmployee_IdAndPayrollYearAndPayrollMonth(employeeId, payrollYear, payrollMonth)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No override exists for employee " + employeeId + " for " + payrollMonth + "/" + payrollYear + " to cancel"));
        BigDecimal oldAmount = existing.getOverriddenAmount();
        overrideRepository.delete(existing);
        overrideRepository.flush();

        auditRepository.save(new PayrollTaxOverrideAudit(employee, financialYear, payrollMonth, payrollYear,
                PayrollTaxOverrideAuditActionType.CANCEL, oldAmount, null, reason, actorName));
    }

    /** The full, immutable CREATE/REPLACE/CANCEL history for one employee/FY, newest first - unlike {@link #overrideHistory}, this never loses an entry to a later replace/cancel. */
    public List<TdsOverrideAuditResponse> auditHistory(Long employeeId, String financialYear) {
        employeeRepository.findById(employeeId).orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
        return auditRepository.findByEmployee_IdAndFinancialYearOrderByCreatedAtDesc(employeeId, financialYear)
                .stream().map(TdsOverrideAuditResponse::from).toList();
    }

    /** Authoritative re-check of chk_override_reason_minlen (V69/B117) - a DTO's own @Size bound is raw-length only and would let whitespace padding slip through to an unhandled 500 at the DB. */
    private static String requireValidReason(String rawReason) {
        String trimmed = rawReason.trim();
        if (trimmed.length() < 10) {
            throw new BusinessRuleViolationException("reason must be at least 10 characters after trimming whitespace");
        }
        return trimmed;
    }

    /**
     * TdsService.override()/cancelOverride() refuse to touch a month once a SalaryTdsEntry
     * (PREPARED or APPROVED) exists for that employee/batch/current run - once a month is under the
     * governed workflow at all, corrections go through Salary TDS Review instead. Acquires the SAME
     * PayrollBatch lock SalaryTdsEntryService.prepare()/approve()/reopen() use first, closing the
     * race where this check could read "not governed yet" a heartbeat before a concurrent prepare()
     * commits.
     */
    private void requireUngoverned(Long employeeId, int payrollYear, int payrollMonth) {
        PayrollMonthlyRecord record = findRecordForMonth(employeeId, payrollYear, payrollMonth);
        if (record == null) {
            return;
        }
        PayrollBatch batch = payrollBatchRepository.lockForUpdate(record.getBatch().getId())
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", record.getBatch().getId()));
        boolean governed = salaryTdsEntryRepository
                .findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(batch.getId(), employeeId, batch.getRunVersion())
                .isPresent();
        if (governed) {
            throw new GovernedTdsEntryLockedException(
                    "This month is governed by a Salary TDS Review entry for employee " + employeeId
                            + " - reopen or edit it there instead of through this legacy override tool");
        }
    }

    /** Belt-and-suspenders consistency check for monthlyBreakdown() - see that method's own comment. */
    private Optional<BigDecimal> governedApprovedAmount(PayrollMonthlyRecord record) {
        PayrollBatch batch = record.getBatch();
        return salaryTdsEntryRepository
                .findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersionAndStatus(
                        batch.getId(), record.getEmployee().getId(), batch.getRunVersion(), SalaryTdsEntryStatus.APPROVED)
                .map(SalaryTdsEntry::getFinalTds);
    }

    private PayrollMonthlyRecord findRecordForMonth(Long employeeId, int payrollYear, int payrollMonth) {
        return recordRepository.findByEmployee_IdAndYearIn(employeeId, List.of(payrollYear)).stream()
                .filter(r -> r.getMonth() == payrollMonth)
                .findFirst().orElse(null);
    }

    private BigDecimal headAmount(PayrollMonthlyRecord record, int headCount) {
        return headItemRepository.findByRecord_TranId(record.getTranId()).stream()
                .filter(item -> item.getHeadCount() == headCount)
                .map(PayrollMonthlyHeadItem::getAmount)
                .findFirst().orElse(BigDecimal.ZERO);
    }

    private static int parseStartYear(String financialYear) {
        String[] parts = financialYear.split("-");
        if (parts.length != 2) {
            throw new BusinessRuleViolationException("financialYear must be in YYYY-YYYY form, e.g. 2026-2027");
        }
        try {
            return Integer.parseInt(parts[0]);
        } catch (NumberFormatException e) {
            throw new BusinessRuleViolationException("financialYear must be in YYYY-YYYY form, e.g. 2026-2027");
        }
    }

    /** April startYear through March startYear+1, in that order. */
    private static List<int[]> fyMonthSequence(int startYear) {
        List<int[]> sequence = new ArrayList<>();
        for (int month = 4; month <= 12; month++) {
            sequence.add(new int[]{month, startYear});
        }
        for (int month = 1; month <= 3; month++) {
            sequence.add(new int[]{month, startYear + 1});
        }
        return sequence;
    }
}
