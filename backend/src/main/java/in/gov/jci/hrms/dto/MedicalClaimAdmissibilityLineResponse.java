package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalAdmissibilityStatus;
import in.gov.jci.hrms.entity.MedicalClaimAdmissibilityLine;

import java.math.BigDecimal;

public record MedicalClaimAdmissibilityLineResponse(
        Long id,
        Long submissionLineId,
        String itemName,
        Long matchedRateMasterId,
        Integer matchedRateMasterVersion,
        BigDecimal claimedAmount,
        BigDecimal ceilingAmount,
        BigDecimal allowedAmount,
        BigDecimal disallowedAmount,
        MedicalAdmissibilityStatus status,
        String reasonCode,
        BigDecimal hrAllowedAmount,
        String hrDecisionReason,
        String hrDecidedByEmployeeCode
) {
    public static MedicalClaimAdmissibilityLineResponse from(MedicalClaimAdmissibilityLine line) {
        return new MedicalClaimAdmissibilityLineResponse(
                line.getId(),
                line.getSubmissionLine().getId(),
                line.getSubmissionLine().getItemName(),
                line.getMatchedRateMaster() != null ? line.getMatchedRateMaster().getId() : null,
                line.getMatchedRateMasterVersion(),
                line.getClaimedAmount(),
                line.getCeilingAmount(),
                line.getAllowedAmount(),
                line.getDisallowedAmount(),
                line.getStatus(),
                line.getReasonCode(),
                line.getHrAllowedAmount(),
                line.getHrDecisionReason(),
                line.getHrDecidedBy() != null ? line.getHrDecidedBy().getEmployeeCode() : null);
    }
}
