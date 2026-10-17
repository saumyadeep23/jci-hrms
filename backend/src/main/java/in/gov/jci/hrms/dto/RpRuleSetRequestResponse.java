package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.RpRuleSetRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Read view for an R&P rule set change request. */
public record RpRuleSetRequestResponse(
        long id,
        String requestNumber,
        String requestType,
        Long targetRuleSetId,
        String targetRuleSetCode,
        String proposedRuleSetCode,
        String proposedTitle,
        String proposedCadre,
        Long proposedFeederGroupId,
        String proposedFeederGroupCode,
        Long proposedTargetGroupId,
        String proposedTargetGroupCode,
        String proposedPromotionMode,
        LocalDate proposedEffectiveFrom,
        LocalDate proposedEffectiveTo,
        String proposedSourceReference,
        String proposedRemarks,
        String status,
        String submittedBy,
        Instant submittedAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewRemarks,
        long version,
        List<RpRuleSetResponse.GradeScaleEntry> proposedFeederScales,
        List<RpRuleSetResponse.GradeScaleEntry> proposedTargetScales,
        Instant createdAt,
        Instant updatedAt
) {
    public static RpRuleSetRequestResponse from(RpRuleSetRequest r) {
        return new RpRuleSetRequestResponse(
                r.getId(),
                r.getRequestNumber(),
                r.getRequestType().name(),
                r.getTargetRuleSet() != null ? r.getTargetRuleSet().getId() : null,
                r.getTargetRuleSet() != null ? r.getTargetRuleSet().getRuleSetCode() : null,
                r.getProposedRuleSetCode(),
                r.getProposedTitle(),
                r.getProposedCadre() != null ? r.getProposedCadre().name() : null,
                r.getProposedFeederGroup() != null ? r.getProposedFeederGroup().getId() : null,
                r.getProposedFeederGroup() != null ? r.getProposedFeederGroup().getGroupCode() : null,
                r.getProposedTargetGroup() != null ? r.getProposedTargetGroup().getId() : null,
                r.getProposedTargetGroup() != null ? r.getProposedTargetGroup().getGroupCode() : null,
                r.getProposedPromotionMode() != null ? r.getProposedPromotionMode().name() : null,
                r.getProposedEffectiveFrom(),
                r.getProposedEffectiveTo(),
                r.getProposedSourceReference(),
                r.getProposedRemarks(),
                r.getStatus().name(),
                r.getSubmittedBy(),
                r.getSubmittedAt(),
                r.getReviewedBy(),
                r.getReviewedAt(),
                r.getReviewRemarks(),
                r.getVersion() != null ? r.getVersion() : 0L,
                r.getProposedFeederScales().stream()
                        .map(gs -> new RpRuleSetResponse.GradeScaleEntry(gs.getId(), gs.getScaleCode(), gs.getHierarchyLevel()))
                        .toList(),
                r.getProposedTargetScales().stream()
                        .map(gs -> new RpRuleSetResponse.GradeScaleEntry(gs.getId(), gs.getScaleCode(), gs.getHierarchyLevel()))
                        .toList(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }
}
