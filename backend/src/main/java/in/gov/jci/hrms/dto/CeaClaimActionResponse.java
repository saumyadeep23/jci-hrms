package in.gov.jci.hrms.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import in.gov.jci.hrms.entity.CeaClaimActionType;
import in.gov.jci.hrms.entity.CeaClaimStatus;
import in.gov.jci.hrms.entity.EmployeeCeaClaimAction;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One entry in a CEA claim's Claim Log & Trail / Claim Register audit logbook. {@code actorRole} is
 * derived from {@code actionType} (not a stored column - see {@code EmployeeCeaClaimAction}'s own
 * javadoc) since it describes the capacity the actor acted in, not their current RBAC roles.
 */
public record CeaClaimActionResponse(
        Long id,
        CeaClaimActionType actionType,
        String actorFullName,
        String actorEmployeeCode,
        String actorRole,
        CeaClaimStatus fromStatus,
        CeaClaimStatus toStatus,
        BigDecimal claimedAmount,
        BigDecimal admissibleAmount,
        BigDecimal passedAmount,
        String remarks,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") Instant actedAt
) {
    public static CeaClaimActionResponse from(EmployeeCeaClaimAction action) {
        return new CeaClaimActionResponse(
                action.getId(),
                action.getActionType(),
                action.getActorFullName(),
                action.getActorEmployeeCode(),
                roleFor(action.getActionType()),
                action.getFromStatus(),
                action.getToStatus(),
                action.getClaimedAmount(),
                action.getAdmissibleAmount(),
                action.getPassedAmount(),
                action.getRemarks(),
                action.getActedAt());
    }

    private static String roleFor(CeaClaimActionType actionType) {
        return switch (actionType) {
            case SUBMIT, DOCUMENT_UPLOAD -> "Employee";
            case HR_VERIFY, HR_REJECT -> "HR Officer";
            case FINANCE_SANCTION, FINANCE_REJECT -> "Finance Officer";
            case PAYROLL_PICKUP -> "System";
        };
    }
}
