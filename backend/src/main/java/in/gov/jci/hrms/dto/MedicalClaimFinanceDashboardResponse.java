package in.gov.jci.hrms.dto;

public record MedicalClaimFinanceDashboardResponse(
        long pendingExaminationCount, long underExaminationCount, long returnedToBillSectionCount
) {
}
