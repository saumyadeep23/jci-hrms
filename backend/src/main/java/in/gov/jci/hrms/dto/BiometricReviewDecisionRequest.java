package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.BiometricReviewStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * PATCH /api/v1/admin/biometric/{employeeId}/status - status must be APPROVED, REJECTED,
 * SUSPENDED, or RE_REGISTRATION_REQUIRED (see BiometricReviewService); PENDING_REVIEW is only ever
 * the auto-assigned state on enrolment, never a target of this endpoint. {@code reason} is
 * mandatory for REJECTED/SUSPENDED and ignored otherwise.
 */
public record BiometricReviewDecisionRequest(
        @NotNull BiometricReviewStatus status,
        @Size(max = 500) String reason
) {
}
