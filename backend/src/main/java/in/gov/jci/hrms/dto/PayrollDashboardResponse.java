package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/** Data behind the Payroll Workspace dashboard.  Monetary figures are sourced from persisted payroll records, never recomputed. */
public record PayrollDashboardResponse(
        int cycleYear,
        int cycleMonth,
        String financialYear,
        Long regionalOfficeId,
        Long selectedBatchId,
        String selectedBatchStatus,
        int cycleEmployeeCount,
        BigDecimal disbursedYtd,
        PayrollDashboardAmountsResponse currentCycle,
        PayrollDashboardAmountsResponse financialYearToDate) {
}
