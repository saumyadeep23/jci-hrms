package in.gov.jci.hrms.dto;

public record MedicalClaimBillSectionDashboardResponse(
        long pendingReceiptCount, long awaitingDecisionCount, long returnedByFinanceCount
) {
}
