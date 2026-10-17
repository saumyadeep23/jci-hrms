package in.gov.jci.hrms.entity;

/**
 * Immutable workflow-action types recorded on {@link TravelClaimAction}. Only the
 * employee-portal subset (CREATE .. OVERNIGHT_STAY_REMOVE) is emitted by the code introduced in
 * TA1; later phases add RETURN/RESUBMIT/HR_VERIFY/HR_APPROVE/HR_REJECT/FINANCIAL_APPROVE/
 * FINANCIAL_REJECT and widen the DB CHECK constraint accordingly.
 */
public enum TravelClaimActionType {
    CREATE,
    UPDATE,
    SUBMIT,
    CANCEL,
    RETURN,
    RESUBMIT,
    HR_VERIFY,
    HR_APPROVE,
    HR_REJECT,
    FINANCIAL_APPROVE,
    FINANCIAL_REJECT,
    JOURNEY_LEG_ADD,
    JOURNEY_LEG_UPDATE,
    JOURNEY_LEG_REMOVE,
    JOURNEY_LEG_REORDER,
    OVERNIGHT_STAY_ADD,
    OVERNIGHT_STAY_UPDATE,
    OVERNIGHT_STAY_REMOVE,
    // TA3: document evidence, employee-claimed DA register, above-ceiling declarations (V213)
    DOCUMENT_ADD,
    DOCUMENT_REMOVE,
    DA_CLAIM_LINE_SET,
    DA_CLAIM_LINE_REMOVE,
    ABOVE_CEILING_DECLARE,

    // TA4: HR Bill Receipt and Verification workspace (V217) - physical-document custody actions.
    // HR_APPROVE is the pre-existing reserved value, now actually emitted: the "forward to
    // Finance" action (SUBMITTED -> HR_APPROVED).
    PHYSICAL_BILL_RECEIVE,
    PHYSICAL_BILL_NOT_RECEIVED,
    PHYSICAL_BILL_REVOKE,
    PHYSICAL_BILL_CHECK_COMPLETE,

    // TA5: Finance Bill Examination, Approval, and Payment Recording workspace (V219).
    // FINANCIAL_APPROVE is the pre-existing reserved value, now actually emitted. The others are
    // new: an examination note never changes claim/finance status; a return-to-HR flips only the
    // orthogonal finance_bill_status (never the claim's own status) back to HR's queue; HR's
    // re-forward after resolving a return is distinct from the original TA4 HR_APPROVE so the two
    // are never confused in the timeline; FINANCE_PAYMENT_RECORD_CREATED marks the moment Finance
    // approval hands the claim off to the existing ClaimSupplementaryBill payment route.
    FINANCE_EXAMINATION_NOTE,
    FINANCE_RETURN_TO_HR,
    HR_REFORWARD_TO_FINANCE,
    FINANCE_PAYMENT_RECORD_CREATED
}
