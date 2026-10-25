package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalPhysicalBillStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record MedicalClaimBillSectionDetailResponse(
        Long id,
        String claimNumber,
        String employeeCode,
        String employeeName,
        BigDecimal totalClaimedAmount,
        BigDecimal totalAllowedAmount,
        ReimbursementClaimStatus status,
        MedicalPhysicalBillStatus physicalBillStatus,
        Instant physicalBillStatusAt,
        String physicalBillStatusByEmployeeCode,
        String physicalBillRemarks,
        Instant physicalBillCheckCompletedAt,
        List<MedicalClaimAdmissibilityLineResponse> admissibilityLines,
        List<MedicalClaimDocumentResponse> documents
) {
    public static MedicalClaimBillSectionDetailResponse from(MedicalClaim claim,
            List<MedicalClaimAdmissibilityLineResponse> admissibilityLines, List<MedicalClaimDocumentResponse> documents) {
        return new MedicalClaimBillSectionDetailResponse(claim.getId(), claim.getClaimNumber(),
                claim.getEmployee().getEmployeeCode(), claim.getEmployee().getFullName(),
                claim.getTotalClaimedAmount(), claim.getTotalAllowedAmount(), claim.getStatus(),
                claim.getPhysicalBillStatus(), claim.getPhysicalBillStatusAt(),
                claim.getPhysicalBillStatusByEmployee() != null ? claim.getPhysicalBillStatusByEmployee().getEmployeeCode() : null,
                claim.getPhysicalBillRemarks(), claim.getPhysicalBillCheckCompletedAt(), admissibilityLines, documents);
    }
}
