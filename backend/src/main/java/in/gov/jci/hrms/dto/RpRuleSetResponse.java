package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.RpPromotionRuleSet;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Read view for an approved R&P promotion rule set. */
public record RpRuleSetResponse(
        long id,
        String ruleSetCode,
        String title,
        String cadre,
        Long departmentId,
        String departmentName,
        Long roId,
        String roName,
        Long dpcId,
        String dpcName,
        long feederGroupId,
        String feederGroupCode,
        String feederGroupTitle,
        long targetGroupId,
        String targetGroupCode,
        String targetGroupTitle,
        String promotionMode,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        String sourceReference,
        String remarks,
        String status,
        long version,
        Long predecessorId,
        List<GradeScaleEntry> feederScales,
        List<GradeScaleEntry> targetScales,
        Instant createdAt,
        Instant updatedAt
) {
    public record GradeScaleEntry(long id, String scaleCode, int hierarchyLevel) {}

    public static RpRuleSetResponse from(RpPromotionRuleSet r) {
        return new RpRuleSetResponse(
                r.getId(),
                r.getRuleSetCode(),
                r.getTitle(),
                r.getCadre().name(),
                r.getDepartment() != null ? r.getDepartment().getId() : null,
                r.getDepartment() != null ? r.getDepartment().getName() : null,
                r.getRegionalOffice() != null ? r.getRegionalOffice().getId() : null,
                r.getRegionalOffice() != null ? r.getRegionalOffice().getName() : null,
                r.getDpc() != null ? r.getDpc().getId() : null,
                r.getDpc() != null ? r.getDpc().getName() : null,
                r.getFeederGroup().getId(),
                r.getFeederGroup().getGroupCode(),
                r.getFeederGroup().getTitle(),
                r.getTargetGroup().getId(),
                r.getTargetGroup().getGroupCode(),
                r.getTargetGroup().getTitle(),
                r.getPromotionMode().name(),
                r.getEffectiveFrom(),
                r.getEffectiveTo(),
                r.getSourceReference(),
                r.getRemarks(),
                r.getStatus().name(),
                r.getVersion() != null ? r.getVersion() : 0L,
                r.getPredecessorId(),
                r.getFeederScales().stream()
                        .map(gs -> new GradeScaleEntry(gs.getId(), gs.getScaleCode(), gs.getHierarchyLevel()))
                        .toList(),
                r.getTargetScales().stream()
                        .map(gs -> new GradeScaleEntry(gs.getId(), gs.getScaleCode(), gs.getHierarchyLevel()))
                        .toList(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }
}
