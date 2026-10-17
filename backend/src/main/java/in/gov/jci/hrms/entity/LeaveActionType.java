package in.gov.jci.hrms.entity;

public enum LeaveActionType {
    SUBMIT,
    RECOMMEND_FORWARD,
    SANCTION,
    REJECT,
    CANCEL,
    /** V118 leave policy: supporting document attached / verified / rejected, Personnel clearance recorded, resumption recorded. */
    EVIDENCE_ATTACHED,
    EVIDENCE_VERIFIED,
    EVIDENCE_REJECTED,
    PERSONNEL_CLEARANCE,
    RESUMPTION,
    CONVERSION_REQUESTED,
    CONVERSION_APPROVED,
    CONVERSION_REJECTED,
    CONVERSION_CANCELLED,
    CONVERTED_FROM
}
