package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecision;
import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecisionType;
import in.gov.jci.hrms.entity.PostAuthorityType;

import java.time.Instant;

public record MedicalClaimAuthorityDecisionResponse(
        Long id,
        Long sanctionId,
        MedicalClaimAuthorityDecisionType decisionType,
        PostAuthorityType authorityType,
        String decidingEmployeeCode,
        String remarks,
        Instant decidedAt,
        Integer cutoffCycleYear,
        Integer cutoffCycleMonth
) {
    public static MedicalClaimAuthorityDecisionResponse from(MedicalClaimAuthorityDecision decision) {
        return new MedicalClaimAuthorityDecisionResponse(decision.getId(), decision.getSanction().getId(),
                decision.getDecisionType(), decision.getAuthorityType(), decision.getDecidingEmployee().getEmployeeCode(),
                decision.getRemarks(), decision.getDecidedAt(), decision.getCutoffCycleYear(), decision.getCutoffCycleMonth());
    }
}
