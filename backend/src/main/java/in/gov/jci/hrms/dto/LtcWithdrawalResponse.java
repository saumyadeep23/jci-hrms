package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcWithdrawal;

import java.time.Instant;

public record LtcWithdrawalResponse(
        Long id,
        String withdrawalRef,
        Long applicationId,
        String employeeCode,
        Long sanctionId,
        boolean postSanction,
        String status,
        String withdrawalReason,
        Instant requestedAt,
        String requestedByEmployeeCode,
        Instant reviewedAt,
        String reviewedByEmployeeCode,
        String reviewRemarks,
        boolean entitlementRestored,
        String downstreamBlockReason
) {
    public static LtcWithdrawalResponse from(LtcWithdrawal w) {
        return new LtcWithdrawalResponse(
                w.getId(),
                w.getWithdrawalRef(),
                w.getApplication().getId(),
                w.getEmployeeCode(),
                w.getSanction() != null ? w.getSanction().getId() : null,
                w.isPostSanction(),
                w.getStatus().name(),
                w.getWithdrawalReason(),
                w.getRequestedAt(),
                w.getRequestedByEmployeeCode(),
                w.getReviewedAt(),
                w.getReviewedByEmployeeCode(),
                w.getReviewRemarks(),
                w.isEntitlementRestored(),
                w.getDownstreamBlockReason()
        );
    }
}
