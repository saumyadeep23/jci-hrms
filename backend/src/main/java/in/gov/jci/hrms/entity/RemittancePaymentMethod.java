package in.gov.jci.hrms.entity;

/** Manual export + reference capture only in this phase - no live bank integration (see the Payments & Remittance plan). */
public enum RemittancePaymentMethod {
    NEFT,
    RTGS,
    CHEQUE,
    MANUAL
}
