package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.QualificationChangeRequestType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * ESS submission body for POST /api/v1/ess/qualifications/change-requests.
 * existingQualificationId is required for CORRECT, must be null for ADD
 * (validated in the service, not here, since it's conditional on requestType).
 * evidenceS3Key/OriginalFilename come from a prior document upload call,
 * same two-step pattern as every other change-request type in this phase.
 */
public record QualificationChangeRequestCreateRequest(
        @NotNull QualificationChangeRequestType requestType,
        Long existingQualificationId,
        @NotNull @Valid QualificationRequest payload,
        @NotBlank String reason,
        String evidenceS3Key,
        String evidenceOriginalFilename
) {
}
