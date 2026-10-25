package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimSubmission;

import java.math.BigDecimal;
import java.time.Instant;

public record MedicalClaimSubmissionResponse(
        Long id,
        Long claimId,
        int version,
        Instant submittedAt,
        String submittedByEmployeeCode,
        BigDecimal totalClaimedAmount
) {
    public static MedicalClaimSubmissionResponse from(MedicalClaimSubmission submission) {
        return new MedicalClaimSubmissionResponse(
                submission.getId(),
                submission.getClaim().getId(),
                submission.getVersion(),
                submission.getSubmittedAt(),
                submission.getSubmittedBy().getEmployeeCode(),
                submission.getTotalClaimedAmount());
    }
}
