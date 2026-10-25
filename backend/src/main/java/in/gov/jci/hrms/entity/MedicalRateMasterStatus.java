package in.gov.jci.hrms.entity;

/**
 * PENDING_REVIEW is the only state a freshly-submitted row can be in; a checker moves it to
 * either ACTIVE or REJECTED. ACTIVE rows are superseded (not deleted) by a later ACTIVE row for
 * the same (category, itemCode, gradeScale) key; INACTIVE is for an approved row an authorized
 * official has deliberately withdrawn without replacing it yet.
 */
public enum MedicalRateMasterStatus {
    PENDING_REVIEW,
    ACTIVE,
    INACTIVE,
    REJECTED,
    SUPERSEDED
}
