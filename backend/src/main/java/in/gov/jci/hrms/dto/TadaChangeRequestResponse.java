package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TadaChangeAction;
import in.gov.jci.hrms.entity.TadaChangeTargetType;
import in.gov.jci.hrms.entity.TadaMasterChangeRequest;
import in.gov.jci.hrms.entity.TadaMasterChangeStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

public record TadaChangeRequestResponse(
        Long id,
        String requestNumber,
        TadaChangeTargetType targetType,
        TadaChangeAction action,
        Long targetEntitlementId,
        Map<String, Object> proposedPayload,
        LocalDate effectiveFrom,
        String justification,
        TadaMasterChangeStatus status,
        Long createdBy,
        Long submittedBy,
        Instant submittedAt,
        Long verifiedBy,
        Instant verifiedAt,
        String verifyRemarks,
        Long decidedBy,
        Instant decidedAt,
        String decisionRemarks,
        Instant createdAt,
        Instant updatedAt
) {
    public static TadaChangeRequestResponse from(TadaMasterChangeRequest r, Map<String, Object> parsedPayload) {
        return new TadaChangeRequestResponse(
                r.getId(), r.getRequestNumber(), r.getTargetType(), r.getAction(),
                r.getTargetEntitlement() != null ? r.getTargetEntitlement().getId() : null,
                parsedPayload, r.getEffectiveFrom(), r.getJustification(), r.getStatus(),
                r.getCreatedBy(), r.getSubmittedBy(), r.getSubmittedAt(),
                r.getVerifiedBy(), r.getVerifiedAt(), r.getVerifyRemarks(),
                r.getDecidedBy(), r.getDecidedAt(), r.getDecisionRemarks(),
                r.getCreatedAt(), r.getUpdatedAt());
    }
}
