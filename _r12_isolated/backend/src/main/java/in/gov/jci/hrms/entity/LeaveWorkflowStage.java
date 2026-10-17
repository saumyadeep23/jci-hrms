package in.gov.jci.hrms.entity;

/**
 * The multi-tier routing stage of a LeaveApplication - tracked separately from its own
 * LeaveApplicationStatus, which stays the authoritative state for balance-reservation logic. A
 * A DRAFT remains explicitly DRAFT until submit() completes validation, route snapshotting and
 * balance reservation. The database check constraint permits every value declared here.
 */
public enum LeaveWorkflowStage {
    DRAFT,
    PENDING_VERIFICATION,
    BALANCE_HELD,
    SUBMITTED,
    RECOMMENDED,
    SANCTIONED,
    REJECTED,
    CANCELLED
}
