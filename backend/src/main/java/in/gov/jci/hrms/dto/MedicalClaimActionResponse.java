package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimAction;
import in.gov.jci.hrms.entity.MedicalClaimActionType;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;

import java.time.Instant;

public record MedicalClaimActionResponse(
        Long id,
        MedicalClaimActionType actionType,
        String actorEmployeeCode,
        ReimbursementClaimStatus fromStatus,
        ReimbursementClaimStatus toStatus,
        String actionReason,
        Instant actedAt
) {
    public static MedicalClaimActionResponse from(MedicalClaimAction action) {
        return new MedicalClaimActionResponse(action.getId(), action.getActionType(), action.getActorEmployeeCode(),
                action.getFromStatus(), action.getToStatus(), action.getActionReason(), action.getActedAt());
    }
}
