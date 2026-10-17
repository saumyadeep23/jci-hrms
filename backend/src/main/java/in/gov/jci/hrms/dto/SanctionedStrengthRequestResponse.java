package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.SanctionedGroupRequestStatus;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedScaleGroupRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record SanctionedStrengthRequestResponse(
        Long id,
        String requestNumber,
        SanctionedGroupRequestType requestType,
        Long targetGroupId,
        String targetGroupCode,
        String proposedGroupCode,
        String proposedTitle,
        Cadre proposedCadre,
        Long proposedDepartmentId,
        Long proposedRoId,
        Long proposedDpcId,
        Integer proposedSanctionedNumber,
        LocalDate proposedEffectiveFrom,
        String proposedSourceReference,
        String proposedRemarks,
        List<Long> proposedGradeScaleIds,
        String proposedDepartmentName,
        String proposedRoName,
        String proposedDpcName,
        List<SanctionedStrengthGroupResponse.GradeScaleEntry> proposedGradeScales,
        List<SanctionedStrengthGroupResponse.AllowedCombinationEntry> proposedCombinations,
        SanctionedGroupRequestStatus status,
        String submittedBy,
        Instant submittedAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewRemarks,
        Long version,
        Instant createdAt
) {
    public static SanctionedStrengthRequestResponse from(SanctionedScaleGroupRequest r) {
        return new SanctionedStrengthRequestResponse(
                r.getId(),
                r.getRequestNumber(),
                r.getRequestType(),
                r.getTargetGroup() != null ? r.getTargetGroup().getId() : null,
                r.getTargetGroup() != null ? r.getTargetGroup().getGroupCode() : null,
                r.getProposedGroupCode(),
                r.getProposedTitle(),
                r.getProposedCadre(),
                r.getProposedDepartment() != null ? r.getProposedDepartment().getId() : null,
                r.getProposedRegionalOffice() != null ? r.getProposedRegionalOffice().getId() : null,
                r.getProposedDpc() != null ? r.getProposedDpc().getId() : null,
                r.getProposedSanctionedNumber(),
                r.getProposedEffectiveFrom(),
                r.getProposedSourceReference(),
                r.getProposedRemarks(),
                r.getProposedGradeScales().stream().map(gs -> gs.getId()).toList(),
                r.getProposedDepartment() != null ? r.getProposedDepartment().getName() : null,
                r.getProposedRegionalOffice() != null ? r.getProposedRegionalOffice().getName() : null,
                r.getProposedDpc() != null ? r.getProposedDpc().getName() : null,
                r.getProposedGradeScales().stream()
                        .map(gs -> new SanctionedStrengthGroupResponse.GradeScaleEntry(gs.getId(), gs.getScaleCode(), gs.idaScaleLabel()))
                        .toList(),
                r.getProposedCombinations().stream()
                        .map(c -> new SanctionedStrengthGroupResponse.AllowedCombinationEntry(c.getDesignation().getId(), c.getDesignation().getTitle(), c.getGradeScale().getId(), c.getGradeScale().getScaleCode()))
                        .toList(),
                r.getStatus(),
                r.getSubmittedBy(),
                r.getSubmittedAt(),
                r.getReviewedBy(),
                r.getReviewedAt(),
                r.getReviewRemarks(),
                r.getVersion(),
                r.getCreatedAt()
        );
    }
}
