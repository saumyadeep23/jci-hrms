package in.gov.jci.hrms.entity;

/** Entries in employee_cea_claim_actions (V264) - the Claim Log & Trail / Claim Register's audit source. */
public enum CeaClaimActionType {
    SUBMIT,
    DOCUMENT_UPLOAD,
    HR_VERIFY,
    HR_REJECT,
    FINANCE_SANCTION,
    FINANCE_REJECT,
    PAYROLL_PICKUP
}
