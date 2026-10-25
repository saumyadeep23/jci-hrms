package in.gov.jci.hrms.entity;

/** payroll_batch_calculation_attempt_recipients.status - matches its DB CHECK constraint exactly. PENDING -> CLAIMED (atomic, before an SMTP call) -> SENT, or back to FAILED/PENDING for a capped, backed-off retry. */
public enum PayrollTdsNotificationRecipientStatus {
    PENDING,
    CLAIMED,
    SENT,
    FAILED
}
