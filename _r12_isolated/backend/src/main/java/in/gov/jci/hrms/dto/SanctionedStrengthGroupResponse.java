package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.SanctionedGroupStatus;
import in.gov.jci.hrms.entity.SanctionedScaleGroup;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record SanctionedStrengthGroupResponse(
        Long id,
        String groupCode,
        String title,
        Cadre cadre,
        Long departmentId,
        String departmentName,
        Long roId,
        String roName,
        Long dpcId,
        String dpcName,
        int sanctionedNumber,
        LocalDate effectiveFrom,
        String sourceReference,
        String remarks,
        SanctionedGroupStatus status,
        Long version,
        List<GradeScaleEntry> gradeScales,
        List<AllowedCombinationEntry> allowedCombinations,
        Instant createdAt,
        Instant updatedAt
) {
    public record GradeScaleEntry(Long id, String scaleCode, String description) {}
    public record AllowedCombinationEntry(Long designationId, String designationTitle,
                                           Long gradeScaleId, String scaleCode) {}

    public static SanctionedStrengthGroupResponse from(SanctionedScaleGroup g) {
        List<GradeScaleEntry> scales = g.getGradeScales().stream()
                .map(s -> new GradeScaleEntry(
                        s.getGradeScale().getId(),
                        s.getGradeScale().getScaleCode(),
                        s.getGradeScale().getScaleCode()))
                .toList();
        List<AllowedCombinationEntry> combos = g.getAllowedCombinations().stream()
                .map(c -> new AllowedCombinationEntry(
                        c.getDesignation().getId(),
                        c.getDesignation().getTitle(),
                        c.getGradeScale().getId(),
                        c.getGradeScale().getScaleCode()))
                .toList();
        return new SanctionedStrengthGroupResponse(
                g.getId(), g.getGroupCode(), g.getTitle(), g.getCadre(),
                g.getDepartment() != null ? g.getDepartment().getId() : null,
                g.getDepartment() != null ? g.getDepartment().getName() : null,
                g.getRegionalOffice() != null ? g.getRegionalOffice().getId() : null,
                g.getRegionalOffice() != null ? g.getRegionalOffice().getName() : null,
                g.getDpc() != null ? g.getDpc().getId() : null,
                g.getDpc() != null ? g.getDpc().getName() : null,
                g.getSanctionedNumber(),
                g.getEffectiveFrom(),
                g.getSourceReference(),
                g.getRemarks(),
                g.getStatus(),
                g.getVersion(),
                scales, combos,
                g.getCreatedAt(), g.getUpdatedAt()
        );
    }
}
