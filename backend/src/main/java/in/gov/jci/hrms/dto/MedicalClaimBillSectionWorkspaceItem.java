package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalPhysicalBillStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record MedicalClaimBillSectionWorkspaceItem(
        Long id,
        String claimNumber,
        String employeeCode,
        String employeeName,
        BigDecimal totalClaimedAmount,
        ReimbursementClaimStatus status,
        MedicalPhysicalBillStatus physicalBillStatus,
        LocalDate submissionDate,
        Instant physicalBillCheckCompletedAt
) {
    public static MedicalClaimBillSectionWorkspaceItem from(MedicalClaim claim) {
        return new MedicalClaimBillSectionWorkspaceItem(claim.getId(), claim.getClaimNumber(),
                claim.getEmployee().getEmployeeCode(), claim.getEmployee().getFullName(),
                claim.getTotalClaimedAmount(), claim.getStatus(), claim.getPhysicalBillStatus(),
                claim.getSubmissionDate(), claim.getPhysicalBillCheckCompletedAt());
    }
}
