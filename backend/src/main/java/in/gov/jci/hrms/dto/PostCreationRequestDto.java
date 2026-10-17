package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostCreationRequestType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Maker's submission payload for both CREATE_POST and IDENTITY_CHANGE requests.
 * For IDENTITY_CHANGE, targetPostId is required; for CREATE_POST it must be null.
 */
public record PostCreationRequestDto(
        @NotNull PostCreationRequestType requestType,
        Long targetPostId,
        @NotBlank @Size(max = 150) String proposedTitle,
        @NotNull Long proposedDepartmentId,
        @NotNull Long proposedDesignationId,
        Long proposedRoId,
        Long proposedDpcId,
        /** Grade-scale code (e.g. "E3") from grade_scale_master.scale_code */
        @NotBlank @Size(max = 20) String proposedGradeSegment,
        @NotNull Boolean proposedBudgeted,
        @NotNull LocalDate effectiveFrom,
        @Size(max = 200) String orderReference,
        @NotBlank String reason,
        /** Mandatory for every post that is not the current HEAD_OF_ORGANISATION. */
        Long proposedOperationalReportingPostId,
        Long proposedAdministrativeReportingPostId,
        Long proposedAcceptingAuthorityPostId,
        Long proposedSanctionedGroupId,
        @Size(max = 40) String unmappedReasonCode,
        @Size(max = 2000) String unmappedJustification
) {
    /** Backward-compatible constructor for existing API clients while V156 is unreleased. */
    public PostCreationRequestDto(
            PostCreationRequestType requestType, Long targetPostId, String proposedTitle,
            Long proposedDepartmentId, Long proposedDesignationId, Long proposedRoId, Long proposedDpcId,
            String proposedGradeSegment, Boolean proposedBudgeted, LocalDate effectiveFrom,
            String orderReference, String reason, Long proposedOperationalReportingPostId,
            Long proposedAdministrativeReportingPostId, Long proposedAcceptingAuthorityPostId) {
        this(requestType, targetPostId, proposedTitle, proposedDepartmentId, proposedDesignationId,
                proposedRoId, proposedDpcId, proposedGradeSegment, proposedBudgeted, effectiveFrom,
                orderReference, reason, proposedOperationalReportingPostId,
                proposedAdministrativeReportingPostId, proposedAcceptingAuthorityPostId,
                null, null, null);
    }
}
