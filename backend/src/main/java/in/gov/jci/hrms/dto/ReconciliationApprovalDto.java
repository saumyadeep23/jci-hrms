package in.gov.jci.hrms.dto;

/** Checker approval or rejection decision; used for hold-approve, hold-reject, clearance-approve, clearance-reject. */
public record ReconciliationApprovalDto(
        Long expectedVersion,
        String remarks
) {}
