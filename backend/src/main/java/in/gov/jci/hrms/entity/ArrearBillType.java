package in.gov.jci.hrms.entity;

/**
 * Arrear types with no automated calculation engine elsewhere in this codebase (see V205's
 * migration comment) - the Arrear Bill Ledger's manual-entry maker-checker coverage.
 */
public enum ArrearBillType {
    PAY_FIXATION,
    PROMOTION,
    INCREMENT,
    PAY_REVISION,
    ATTENDANCE_LWP_CORRECTION,
    CLAIM_CORRECTION_TOPUP
}
