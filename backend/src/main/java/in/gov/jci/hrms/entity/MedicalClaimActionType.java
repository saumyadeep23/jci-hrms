package in.gov.jci.hrms.entity;

/** MED-5/6/7: the Bill Section/Finance/Director Finance/Managing Director decision events recorded on {@link MedicalClaimAction}. */
public enum MedicalClaimActionType {
    PHYSICAL_BILL_RECEIVE,
    PHYSICAL_BILL_NOT_RECEIVED,
    PHYSICAL_BILL_REVOKE,
    PHYSICAL_BILL_CHECK_COMPLETE,
    HR_LINE_OVERRIDE,
    HR_RETURN_TO_EMPLOYEE,
    HR_FORWARD_TO_FINANCE,
    HR_REJECT,
    HR_REFORWARD_TO_FINANCE,
    FINANCE_EXAMINATION_NOTE,
    FINANCE_RETURN_TO_BILL_SECTION,
    FINANCE_SANCTION,
    FINANCE_REJECT,
    DF_CONCURRENCE,
    DF_NON_CONCURRENCE,
    MD_APPROVAL,
    MD_NON_APPROVAL
}
