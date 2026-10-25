package in.gov.jci.hrms.dto;

public record MedicalClaimEmployeeDashboardResponse(
        long draftCount, long submittedCount, long verifiedByHrCount, long approvedByFinanceCount,
        long rejectedCount, long paymentReadyCount
) {
}
