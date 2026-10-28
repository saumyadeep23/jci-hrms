package in.gov.jci.hrms.entity;

/** Resolution of a RemittanceDuplicatePaymentException - always an explicit, evidence-required operator action, never automatic. */
public enum RemittanceExceptionStatus {
    OPEN,
    RESOLVED_SINGLE_PAYMENT,
    RESOLVED_DOUBLE_PAYMENT
}
