package in.gov.jci.hrms.entity;

/** Case lifecycle; APPROVED is a locked panel decision, never a promotion order. */
public enum RpCaseStatus {
    DRAFT,
    FROZEN,
    PROCEEDINGS_RECORDED,
    APPROVED,
    EXPIRED,
    REJECTED
}
