package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostCreationRequest;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;

import java.time.Instant;
import java.time.LocalDate;

public record PostCreationRequestResponse(
        Long id,
        String requestNumber,
        PostCreationRequestType requestType,
        PostCreationRequestStatus status,
        Long targetPostId,
        String targetPostNumber,
        String proposedTitle,
        Long proposedDepartmentId,
        String proposedDepartmentName,
        Long proposedDesignationId,
        String proposedDesignationTitle,
        Long proposedRoId,
        String proposedRoName,
        Long proposedDpcId,
        String proposedDpcName,
        String proposedUnitSegment,
        String proposedGradeSegment,
        boolean proposedBudgeted,
        LocalDate effectiveFrom,
        String orderReference,
        String reason,
        String submittedBy,
        Instant submittedAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewRemarks,
        Long version,
        Instant createdAt,
        Long proposedOperationalReportingPostId,
        String proposedOperationalReportingPostTitle,
        Long proposedAdministrativeReportingPostId,
        String proposedAdministrativeReportingPostTitle,
        Long proposedAcceptingAuthorityPostId,
        String proposedAcceptingAuthorityPostTitle
        ,Long proposedSanctionedGroupId
        ,String proposedSanctionedGroupCode
        ,String unmappedReasonCode
        ,String unmappedJustification
) {
    /** Compatibility constructor for callers compiled before V156 request fields. */
    public PostCreationRequestResponse(
            Long id, String requestNumber, PostCreationRequestType requestType, PostCreationRequestStatus status,
            Long targetPostId, String targetPostNumber, String proposedTitle, Long proposedDepartmentId,
            String proposedDepartmentName, Long proposedDesignationId, String proposedDesignationTitle,
            Long proposedRoId, String proposedRoName, Long proposedDpcId, String proposedDpcName,
            String proposedUnitSegment, String proposedGradeSegment, boolean proposedBudgeted, LocalDate effectiveFrom,
            String orderReference, String reason, String submittedBy, Instant submittedAt, String reviewedBy,
            Instant reviewedAt, String reviewRemarks, Long version, Instant createdAt,
            Long proposedOperationalReportingPostId, String proposedOperationalReportingPostTitle,
            Long proposedAdministrativeReportingPostId, String proposedAdministrativeReportingPostTitle,
            Long proposedAcceptingAuthorityPostId, String proposedAcceptingAuthorityPostTitle) {
        this(id, requestNumber, requestType, status, targetPostId, targetPostNumber, proposedTitle,
                proposedDepartmentId, proposedDepartmentName, proposedDesignationId, proposedDesignationTitle,
                proposedRoId, proposedRoName, proposedDpcId, proposedDpcName, proposedUnitSegment,
                proposedGradeSegment, proposedBudgeted, effectiveFrom, orderReference, reason, submittedBy,
                submittedAt, reviewedBy, reviewedAt, reviewRemarks, version, createdAt,
                proposedOperationalReportingPostId, proposedOperationalReportingPostTitle,
                proposedAdministrativeReportingPostId, proposedAdministrativeReportingPostTitle,
                proposedAcceptingAuthorityPostId, proposedAcceptingAuthorityPostTitle, null, null, null, null);
    }
    public static PostCreationRequestResponse from(PostCreationRequest r) {
        return new PostCreationRequestResponse(
                r.getId(),
                r.getRequestNumber(),
                r.getRequestType(),
                r.getStatus(),
                r.getTargetPost() != null ? r.getTargetPost().getId() : null,
                r.getTargetPost() != null ? r.getTargetPost().getPostNumber() : null,
                r.getProposedTitle(),
                r.getProposedDepartment() != null ? r.getProposedDepartment().getId() : null,
                r.getProposedDepartment() != null ? r.getProposedDepartment().getName() : null,
                r.getProposedDesignation() != null ? r.getProposedDesignation().getId() : null,
                r.getProposedDesignation() != null ? r.getProposedDesignation().getTitle() : null,
                r.getProposedRegionalOffice() != null ? r.getProposedRegionalOffice().getId() : null,
                r.getProposedRegionalOffice() != null ? r.getProposedRegionalOffice().getName() : null,
                r.getProposedDpc() != null ? r.getProposedDpc().getId() : null,
                r.getProposedDpc() != null ? r.getProposedDpc().getName() : null,
                r.getProposedUnitSegment(),
                r.getProposedGradeSegment(),
                r.isProposedBudgeted(),
                r.getEffectiveFrom(),
                r.getOrderReference(),
                r.getReason(),
                r.getSubmittedBy(),
                r.getSubmittedAt(),
                r.getReviewedBy(),
                r.getReviewedAt(),
                r.getReviewRemarks(),
                r.getVersion(),
                r.getCreatedAt(),
                r.getProposedOperationalReportingPost() != null ? r.getProposedOperationalReportingPost().getId() : null,
                r.getProposedOperationalReportingPost() != null ? r.getProposedOperationalReportingPost().getTitle() : null,
                r.getProposedAdministrativeReportingPost() != null ? r.getProposedAdministrativeReportingPost().getId() : null,
                r.getProposedAdministrativeReportingPost() != null ? r.getProposedAdministrativeReportingPost().getTitle() : null,
                r.getProposedAcceptingAuthorityPost() != null ? r.getProposedAcceptingAuthorityPost().getId() : null,
                r.getProposedAcceptingAuthorityPost() != null ? r.getProposedAcceptingAuthorityPost().getTitle() : null,
                r.getProposedSanctionedGroup() != null ? r.getProposedSanctionedGroup().getId() : null,
                r.getProposedSanctionedGroup() != null ? r.getProposedSanctionedGroup().getGroupCode() : null,
                r.getUnmappedReasonCode(),
                r.getUnmappedJustification()
        );
    }
}
