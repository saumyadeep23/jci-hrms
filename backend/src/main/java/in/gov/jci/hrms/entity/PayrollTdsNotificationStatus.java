package in.gov.jci.hrms.entity;

/** payroll_batch_calculation_attempts.notification_status - matches its DB CHECK constraint exactly. */
public enum PayrollTdsNotificationStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    PARTIALLY_COMPLETED,
    NOT_APPLICABLE
}
