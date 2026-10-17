package in.gov.jci.hrms.entity;

/** Status of a batch-level outcome or a tracked post-batch system action (Service Book / Payroll). */
public enum BasicPayBatchOperationStatus {
    WAITING,
    PROCESSING,
    COMPLETED,
    FAILED
}
