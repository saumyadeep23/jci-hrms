package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/**
 * Dashboard tab counts/totals. One shape serves the self-service (employee) and admin (HR/Finance)
 * dashboard endpoints alike - the frontend decides which cards to surface per role, same approach as
 * the Payroll workspace's DashboardTab.
 */
public record CeaClaimDashboardResponse(
        long submittedCount,
        long verifiedCount,
        long awaitingPayrollCount,
        long disbursedCount,
        BigDecimal totalClaimedAmount,
        BigDecimal totalSanctionedAmount
) {
}
