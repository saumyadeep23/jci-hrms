package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostRosterMapping;

import java.time.Instant;
import java.time.LocalDate;

public record RosterMappingResponse(
        Long id,
        Long postId,
        String postCode,
        String postTitle,
        Long requestId,
        String requestNumber,
        String rosterCategory,
        String rosterPointReference,
        String liaisonOfficerReference,
        Long liaisonOfficerEmployeeId,
        LocalDate verifiedOn,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        String sourceOrderReference,
        LocalDate sourceOrderDate,
        String approvedBy,
        Instant approvedAt,
        Instant createdAt,
        String businessPostCode,
        String liaisonOfficerEmployeeCode,
        String liaisonOfficerEmployeeName
) {
    /** Pre-business-code shape, kept so existing callers and tests keep compiling. */
    public RosterMappingResponse(
            Long id, Long postId, String postCode, String postTitle, Long requestId, String requestNumber,
            String rosterCategory, String rosterPointReference, String liaisonOfficerReference,
            Long liaisonOfficerEmployeeId, LocalDate verifiedOn, LocalDate effectiveFrom, LocalDate effectiveTo,
            String sourceOrderReference, LocalDate sourceOrderDate, String approvedBy, Instant approvedAt,
            Instant createdAt) {
        this(id, postId, postCode, postTitle, requestId, requestNumber, rosterCategory, rosterPointReference,
                liaisonOfficerReference, liaisonOfficerEmployeeId, verifiedOn, effectiveFrom, effectiveTo,
                sourceOrderReference, sourceOrderDate, approvedBy, approvedAt, createdAt, null, null, null);
    }

    /** Copy carrying the cited Liaison Officer's employee code and name (resolved by the service from the stored id). */
    public RosterMappingResponse withLiaisonOfficer(String employeeCode, String employeeName) {
        return new RosterMappingResponse(id, postId, postCode, postTitle, requestId, requestNumber, rosterCategory,
                rosterPointReference, liaisonOfficerReference, liaisonOfficerEmployeeId, verifiedOn, effectiveFrom,
                effectiveTo, sourceOrderReference, sourceOrderDate, approvedBy, approvedAt, createdAt,
                businessPostCode, employeeCode, employeeName);
    }

    public static RosterMappingResponse from(PostRosterMapping m) {
        return new RosterMappingResponse(
                m.getId(),
                m.getPost().getId(),
                m.getPost().getPostCode(),
                m.getPost().getTitle(),
                m.getRequest() != null ? m.getRequest().getId() : null,
                m.getRequest() != null ? m.getRequest().getRequestNumber() : null,
                m.getRosterCategory(),
                m.getRosterPointReference(),
                m.getLiaisonOfficerReference(),
                m.getLiaisonOfficerEmployeeId(),
                m.getVerifiedOn(),
                m.getEffectiveFrom(),
                m.getEffectiveTo(),
                m.getSourceOrderReference(),
                m.getSourceOrderDate(),
                m.getApprovedBy(),
                m.getApprovedAt(),
                m.getCreatedAt(),
                m.getPost().getBusinessPostCode(),
                null,
                null
        );
    }
}
