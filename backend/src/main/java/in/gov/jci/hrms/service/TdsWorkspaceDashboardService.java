package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TdsWorkspaceDashboardResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollTdsNotificationStatus;
import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import in.gov.jci.hrms.security.SecurityUtils;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

/**
 * TDS Workspace Dashboard - every count is a real query against the data this feature actually
 * produces (no fabricated/placeholder figures). Content is role-aware: Finance/HR sections only
 * populate when the caller holds the corresponding permission; the Employee section is always
 * populated (every authenticated user has their own self-service view).
 */
@Service
@Transactional(readOnly = true)
public class TdsWorkspaceDashboardService {

    private final RbacSecurity rbacSecurity;
    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    private final SalaryTdsEntryRepository salaryTdsEntryRepository;
    private final PayrollBatchCalculationAttemptRepository attemptRepository;
    private final TdsDeclarationComplianceService declarationComplianceService;
    private final EmployeeTaxRegimeDeclarationService employeeTaxRegimeDeclarationService;
    private final TdsService tdsService;
    private Clock clock = Clock.system(TaxRegimeDeclarationWindow.IST);

    public TdsWorkspaceDashboardService(RbacSecurity rbacSecurity, PayrollBatchRepository payrollBatchRepository,
                                         PayrollMonthlyRecordRepository payrollMonthlyRecordRepository,
                                         SalaryTdsEntryRepository salaryTdsEntryRepository,
                                         PayrollBatchCalculationAttemptRepository attemptRepository,
                                         TdsDeclarationComplianceService declarationComplianceService,
                                         EmployeeTaxRegimeDeclarationService employeeTaxRegimeDeclarationService,
                                         TdsService tdsService) {
        this.rbacSecurity = rbacSecurity;
        this.payrollBatchRepository = payrollBatchRepository;
        this.payrollMonthlyRecordRepository = payrollMonthlyRecordRepository;
        this.salaryTdsEntryRepository = salaryTdsEntryRepository;
        this.attemptRepository = attemptRepository;
        this.declarationComplianceService = declarationComplianceService;
        this.employeeTaxRegimeDeclarationService = employeeTaxRegimeDeclarationService;
        this.tdsService = tdsService;
    }

    void setClock(Clock clock) {
        this.clock = clock;
    }

    public TdsWorkspaceDashboardResponse dashboard(Authentication authentication) {
        String currentFinancialYear = TaxRegimeDeclarationWindow.currentFinancialYear(clock);

        TdsWorkspaceDashboardResponse.FinanceSummary finance = null;
        if (rbacSecurity.hasPermission(authentication, "TDS_SALARY_VIEW")) {
            finance = buildFinanceSummary(authentication, currentFinancialYear);
        }

        TdsWorkspaceDashboardResponse.HrSummary hr = null;
        if (rbacSecurity.hasPermission(authentication, "TDS_DECLARATION_COMPLIANCE_VIEW")) {
            hr = buildHrSummary(authentication, currentFinancialYear);
        }

        TdsWorkspaceDashboardResponse.EmployeeSummary employee = buildEmployeeSummary(authentication, currentFinancialYear);

        return new TdsWorkspaceDashboardResponse(finance, hr, employee);
    }

    private TdsWorkspaceDashboardResponse.FinanceSummary buildFinanceSummary(Authentication authentication, String currentFinancialYear) {
        ScopedAccess access = rbacSecurity.resolveScopedAccess(authentication, "TDS_SALARY_VIEW");
        BatchCounts counts = countBatches(access, currentFinancialYear);
        var compliance = declarationComplianceService.complianceSummary(currentFinancialYear, access);

        int notificationFailures = (int) attemptRepository.findAll().stream()
                .filter(a -> a.getNotificationStatus() == PayrollTdsNotificationStatus.FAILED
                        || a.getNotificationStatus() == PayrollTdsNotificationStatus.PARTIALLY_COMPLETED)
                .count();

        return new TdsWorkspaceDashboardResponse.FinanceSummary(counts.awaitingPreparation, counts.awaitingApproval,
                counts.awaitingFinalisation, counts.awaitingRevalidation, counts.approvedTotal,
                compliance.oldCount(), compliance.submittedNewCount(), compliance.pendingCount(), compliance.defaultedNewCount(),
                notificationFailures);
    }

    private TdsWorkspaceDashboardResponse.HrSummary buildHrSummary(Authentication authentication, String currentFinancialYear) {
        ScopedAccess complianceAccess = rbacSecurity.resolveScopedAccess(authentication, "TDS_DECLARATION_COMPLIANCE_VIEW");
        var compliance = declarationComplianceService.complianceSummary(currentFinancialYear, complianceAccess);

        int pending = 0;
        int approved = 0;
        if (rbacSecurity.hasPermission(authentication, "TDS_SALARY_VIEW")) {
            ScopedAccess salaryAccess = rbacSecurity.resolveScopedAccess(authentication, "TDS_SALARY_VIEW");
            for (PayrollBatch batch : payrollBatchRepository.findAll()) {
                if (batch.getStatus() != PayrollBatchStatus.CALCULATED) {
                    continue;
                }
                for (SalaryTdsEntry entry : salaryTdsEntryRepository.findByPayrollBatch_IdAndBatchRunVersion(batch.getId(), batch.getRunVersion())) {
                    if (!inScope(salaryAccess, entry.getEmployee())) {
                        continue;
                    }
                    if (entry.getStatus() == SalaryTdsEntryStatus.APPROVED) {
                        approved++;
                    } else {
                        pending++;
                    }
                }
            }
        }

        return new TdsWorkspaceDashboardResponse.HrSummary(compliance.oldCount(), compliance.submittedNewCount(),
                compliance.pendingCount(), compliance.defaultedNewCount(), pending, approved);
    }

    private TdsWorkspaceDashboardResponse.EmployeeSummary buildEmployeeSummary(Authentication authentication, String currentFinancialYear) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return null;
        }
        var status = employeeTaxRegimeDeclarationService.status(employeeId);
        BigDecimal ytd;
        try {
            ytd = tdsService.monthlyBreakdown(employeeId, currentFinancialYear).ytdTotal();
        } catch (RuntimeException e) {
            ytd = null;
        }
        return new TdsWorkspaceDashboardResponse.EmployeeSummary(status.financialYear(), status.assessmentYear(),
                status.selectedRegime().name(), status.declared(), status.declarationsOpen(), status.deadline(), ytd);
    }

    private record BatchCounts(int awaitingPreparation, int awaitingApproval, int awaitingFinalisation,
                                int awaitingRevalidation, BigDecimal approvedTotal) {
    }

    private BatchCounts countBatches(ScopedAccess access, String currentFinancialYear) {
        int awaitingPreparation = 0;
        int awaitingApproval = 0;
        int awaitingFinalisation = 0;
        int awaitingRevalidation = 0;
        BigDecimal approvedTotal = BigDecimal.ZERO;

        for (PayrollBatch batch : payrollBatchRepository.findAll()) {
            if (batch.getStatus() != PayrollBatchStatus.CALCULATED) {
                continue;
            }
            List<PayrollMonthlyRecord> records = scopedRecords(payrollMonthlyRecordRepository.findByBatch_Id(batch.getId()), access);
            if (records.isEmpty()) {
                continue;
            }
            List<SalaryTdsEntry> entries = salaryTdsEntryRepository.findByPayrollBatch_IdAndBatchRunVersion(batch.getId(), batch.getRunVersion());
            long approvedCount = entries.stream().filter(e -> e.getStatus() == SalaryTdsEntryStatus.APPROVED
                    && inScope(access, e.getEmployee())).count();
            long preparedCount = entries.stream().filter(e -> inScope(access, e.getEmployee())).count();

            if (preparedCount == 0) {
                awaitingPreparation++;
            } else if (approvedCount < records.size()) {
                awaitingApproval++;
            } else {
                awaitingFinalisation++;
            }
            if (batch.getRunVersion() > 1 && approvedCount < records.size()) {
                awaitingRevalidation++;
            }
            if (currentFinancialYear.equals(batch.getFinancialYear())) {
                approvedTotal = approvedTotal.add(entries.stream()
                        .filter(e -> e.getStatus() == SalaryTdsEntryStatus.APPROVED && inScope(access, e.getEmployee()))
                        .map(SalaryTdsEntry::getFinalTds).reduce(BigDecimal.ZERO, BigDecimal::add));
            }
        }
        return new BatchCounts(awaitingPreparation, awaitingApproval, awaitingFinalisation, awaitingRevalidation, approvedTotal);
    }

    private List<PayrollMonthlyRecord> scopedRecords(List<PayrollMonthlyRecord> records, ScopedAccess access) {
        return records.stream().filter(r -> inScope(access, r.getEmployee())).toList();
    }

    private boolean inScope(ScopedAccess access, Employee employee) {
        return switch (access) {
            case ScopedAccess.AllJci ignored -> true;
            case ScopedAccess.Offices offices -> employee.getRegionalOffice() != null
                    && offices.officeIds().contains(employee.getRegionalOffice().getId());
            case ScopedAccess.None ignored -> false;
        };
    }
}
