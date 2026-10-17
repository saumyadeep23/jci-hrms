package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostRosterMappingRequest;
import in.gov.jci.hrms.entity.PostRosterMappingRequestStatus;

import java.time.Instant;
import java.time.LocalDate;

public record RosterMappingRequestResponse(
        Long id,
        String requestNumber,
        Long postId,
        String postCode,
        String postTitle,
        String rosterCategory,
        String rosterPointReference,
        String liaisonOfficerReference,
        Long liaisonOfficerEmployeeId,
        LocalDate verifiedOn,
        LocalDate effectiveFrom,
        String sourceOrderReference,
        LocalDate sourceOrderDate,
        String remarks,
        PostRosterMappingRequestStatus status,
        String submittedBy,
        Instant submittedAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewRemarks,
        Long version,
        Instant createdAt,
        Instant updatedAt,
        String businessPostCode,
        String liaisonOfficerEmployeeCode,
        String liaisonOfficerEmployeeName
) {
    /** Pre-business-code shape, kept so existing callers and tests keep compiling. */
    public RosterMappingRequestResponse(
            Long id, String requestNumber, Long postId, String postCode, String postTitle,
            String rosterCategory, String rosterPointReference, String liaisonOfficerReference,
            Long liaisonOfficerEmployeeId, LocalDate verifiedOn, LocalDate effectiveFrom,
            String sourceOrderReference, LocalDate sourceOrderDate, String remarks,
            PostRosterMappingRequestStatus status, String submittedBy, Instant submittedAt,
            String reviewedBy, Instant reviewedAt, String reviewRemarks,
            Long version, Instant createdAt, Instant updatedAt) {
        this(id, requestNumber, postId, postCode, postTitle, rosterCategory, rosterPointReference,
                liaisonOfficerReference, liaisonOfficerEmployeeId, verifiedOn, effectiveFrom,
                sourceOrderReference, sourceOrderDate, remarks, status, submittedBy, submittedAt,
                reviewedBy, reviewedAt, reviewRemarks, version, createdAt, updatedAt, null, null, null);
    }

    /** Copy carrying the cited Liaison Officer's employee code and name (resolved by the service from the stored id). */
    public RosterMappingRequestResponse withLiaisonOfficer(String employeeCode, String employeeName) {
        return new RosterMappingRequestResponse(id, requestNumber, postId, postCode, postTitle, rosterCategory,
                rosterPointReference, liaisonOfficerReference, liaisonOfficerEmployeeId, verifiedOn, effectiveFrom,
                sourceOrderReference, sourceOrderDate, remarks, status, submittedBy, submittedAt, reviewedBy,
                reviewedAt, reviewRemarks, version, createdAt, updatedAt, businessPostCode,
                employeeCode, employeeName);
    }

    public static RosterMappingRequestResponse from(PostRosterMappingRequest r) {
        return new RosterMappingRequestResponse(
                r.getId(),
                r.getRequestNumber(),
                r.getPost().getId(),
                r.getPost().getPostCode(),
                r.getPost().getTitle(),
                r.getRosterCategory(),
                r.getRosterPointReference(),
                r.getLiaisonOfficerReference(),
                r.getLiaisonOfficerEmployeeId(),
                r.getVerifiedOn(),
                r.getEffectiveFrom(),
                r.getSourceOrderReference(),
                r.getSourceOrderDate(),
                r.getRemarks(),
                r.getStatus(),
                r.getSubmittedBy(),
                r.getSubmittedAt(),
                r.getReviewedBy(),
                r.getReviewedAt(),
                r.getReviewRemarks(),
                r.getVersion(),
                r.getCreatedAt(),
                r.getUpdatedAt(),
                r.getPost().getBusinessPostCode(),
                null,
                null
        );
    }
}
