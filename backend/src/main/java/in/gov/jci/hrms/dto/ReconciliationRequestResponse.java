package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostReconciliationRequest;
import in.gov.jci.hrms.entity.ReconciliationRequestStatus;

import java.time.Instant;
import java.time.LocalDate;

public record ReconciliationRequestResponse(
        Long id,
        String requestNumber,
        Long targetPostId,
        String targetPostCode,
        String targetPostTitle,
        ReconciliationRequestStatus status,
        String freezeReason,
        String discrepancySummary,
        String sourceDocRefs,
        LocalDate requestedEffectiveDate,
        String clearanceReference,
        LocalDate clearanceOrderDate,
        String approvedCorrectionDetails,
        String submittedBy,
        Instant submittedAt,
        String holdReviewedBy,
        Instant holdReviewedAt,
        String holdReviewRemarks,
        String clearanceSubmittedBy,
        Instant clearanceSubmittedAt,
        String clearanceReviewedBy,
        Instant clearanceReviewedAt,
        String clearanceReviewRemarks,
        Long version,
        Instant createdAt,
        Instant updatedAt,
        String targetBusinessPostCode
) {
    /** Pre-business-code shape, kept so existing callers and tests keep compiling. */
    public ReconciliationRequestResponse(
            Long id, String requestNumber, Long targetPostId, String targetPostCode, String targetPostTitle,
            ReconciliationRequestStatus status, String freezeReason, String discrepancySummary,
            String sourceDocRefs, LocalDate requestedEffectiveDate, String clearanceReference,
            LocalDate clearanceOrderDate, String approvedCorrectionDetails, String submittedBy,
            Instant submittedAt, String holdReviewedBy, Instant holdReviewedAt, String holdReviewRemarks,
            String clearanceSubmittedBy, Instant clearanceSubmittedAt, String clearanceReviewedBy,
            Instant clearanceReviewedAt, String clearanceReviewRemarks, Long version,
            Instant createdAt, Instant updatedAt) {
        this(id, requestNumber, targetPostId, targetPostCode, targetPostTitle, status, freezeReason,
                discrepancySummary, sourceDocRefs, requestedEffectiveDate, clearanceReference,
                clearanceOrderDate, approvedCorrectionDetails, submittedBy, submittedAt, holdReviewedBy,
                holdReviewedAt, holdReviewRemarks, clearanceSubmittedBy, clearanceSubmittedAt,
                clearanceReviewedBy, clearanceReviewedAt, clearanceReviewRemarks, version,
                createdAt, updatedAt, null);
    }

    public static ReconciliationRequestResponse from(PostReconciliationRequest r) {
        return new ReconciliationRequestResponse(
                r.getId(),
                r.getRequestNumber(),
                r.getTargetPost().getId(),
                r.getTargetPost().getPostCode(),
                r.getTargetPost().getTitle(),
                r.getStatus(),
                r.getFreezeReason(),
                r.getDiscrepancySummary(),
                r.getSourceDocRefs(),
                r.getRequestedEffectiveDate(),
                r.getClearanceReference(),
                r.getClearanceOrderDate(),
                r.getApprovedCorrectionDetails(),
                r.getSubmittedBy(),
                r.getSubmittedAt(),
                r.getHoldReviewedBy(),
                r.getHoldReviewedAt(),
                r.getHoldReviewRemarks(),
                r.getClearanceSubmittedBy(),
                r.getClearanceSubmittedAt(),
                r.getClearanceReviewedBy(),
                r.getClearanceReviewedAt(),
                r.getClearanceReviewRemarks(),
                r.getVersion(),
                r.getCreatedAt(),
                r.getUpdatedAt(),
                r.getTargetPost().getBusinessPostCode()
        );
    }
}
