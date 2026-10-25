package in.gov.jci.hrms.dto;

import java.util.List;

public record MedicalClaimManagingDirectorDashboardResponse(
        long awaitingApprovalCount, List<Long> awaitingClaimIds, int currentCutoffCycleYear, int currentCutoffCycleMonth,
        long approvedInCurrentCycleCount
) {
}
