package in.gov.jci.hrms.entity;

/** The three employee-initiated JCIECCS loan actions that require admin approval before execution
 * (spec sections 3/5): a brand-new loan, a restructure of an existing ACTIVE loan, or a top-up of one. */
public enum JciEccsLoanRequestType {
    NEW_LOAN,
    RESTRUCTURE,
    TOPUP
}
