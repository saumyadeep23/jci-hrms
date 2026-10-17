package in.gov.jci.hrms.dto;


public record LeaveForwardRequest(
        /** Ignored by the service: the next desk is ALWAYS the next node of the frozen proper-channel route (LeaveSanctionAuthorityResolver.nextLeaveAssignee). Kept optional for old clients. */
        Long forwardedToEmployeeId,
        String remarks
) {
}
