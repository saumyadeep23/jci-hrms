package in.gov.jci.hrms.entity;

/** payroll_batches.payment_status (V242) - separate from PayrollBatchStatus's lifecycle stage: a batch can sit DISBURSED while its actual bank payment is still PROCESSING or came back FAILED. */
public enum PayrollBatchPaymentStatus {
    PENDING,
    PROCESSING,
    PAID,
    FAILED
}
