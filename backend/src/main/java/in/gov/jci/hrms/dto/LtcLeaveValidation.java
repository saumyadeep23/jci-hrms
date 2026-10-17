package in.gov.jci.hrms.dto;

import java.time.LocalDate;

/**
 * ALMS leave validation result for LTC.
 *
 * <p>LTC may reference leave in PENDING_APPROVAL or APPROVED (sanctioned) state.
 * Sanction-time validation requires APPROVED; any other state fails closed.
 *
 * <p>The revalidatedAt field records when this object was produced — callers
 * should treat results as stale after any significant delay and revalidate.
 */
public record LtcLeaveValidation(
        Long leaveApplicationId,
        String leaveTypeCode,
        String leaveTypeName,
        LocalDate startDate,
        LocalDate endDate,
        String currentStatus,       // raw LeaveApplicationStatus name
        boolean validForReference,  // true if PENDING_APPROVAL or APPROVED
        boolean validForSanction,   // true only if APPROVED
        String validationMessage,
        java.time.Instant revalidatedAt
) {

    public enum LeaveState {
        /** Leave is PENDING_APPROVAL — valid for LTC application but not yet for sanction. */
        PENDING,
        /** Leave is APPROVED — valid for sanction. */
        SANCTIONED,
        /** Leave is in a state that disqualifies it from LTC use (DRAFT/REJECTED/CANCELLED/CONVERTED). */
        DISQUALIFIED,
        /** No leave application found for the given ID. */
        NOT_FOUND,
        /** Leave belongs to a different employee. */
        EMPLOYEE_MISMATCH
    }
}
