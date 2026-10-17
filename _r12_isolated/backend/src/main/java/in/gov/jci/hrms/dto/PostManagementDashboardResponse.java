package in.gov.jci.hrms.dto;

public record PostManagementDashboardResponse(
        long totalSanctioned,
        long occupied,
        long vacant,
        long frozen,
        long abolished,
        long pendingCreationRequests,
        long pendingReconApprovals
) {}
