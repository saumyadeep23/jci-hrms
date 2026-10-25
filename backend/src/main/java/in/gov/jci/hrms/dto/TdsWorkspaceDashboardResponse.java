package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record TdsWorkspaceDashboardResponse(FinanceSummary financeSummary, HrSummary hrSummary, EmployeeSummary employeeSummary) {

    public record FinanceSummary(
            int batchesAwaitingPreparation,
            int batchesAwaitingApproval,
            int batchesAwaitingFinalisation,
            int batchesRequiringRevalidation,
            BigDecimal monthlyTdsTotal,
            int oldCount,
            int submittedNewCount,
            int pendingCount,
            int defaultedNewCount,
            int notificationFailures) {
    }

    public record HrSummary(
            int oldCount,
            int submittedNewCount,
            int pendingCount,
            int defaultedNewCount,
            int salaryTdsPendingInScope,
            int salaryTdsApprovedInScope) {
    }

    public record EmployeeSummary(
            String financialYear, String assessmentYear, String selectedRegime, boolean declared,
            boolean declarationsOpen, Instant deadline, BigDecimal ytdTds) {
    }
}
