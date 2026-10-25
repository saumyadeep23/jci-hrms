package in.gov.jci.hrms.entity;

/** MED-4: the outcome of matching one frozen submission line against MED-1's rate masters. */
public enum MedicalAdmissibilityStatus {
    /** An exact (category, itemCode, grade-or-ungraded) ACTIVE rate master row was found. */
    MATCHED,
    /** An itemCode was recorded but no ACTIVE rate master row matches it for this category/grade. */
    NO_RATE_MASTER_MATCH,
    /** No itemCode was recorded on the line (manual entry, no lookup performed) - never guessed at. */
    UNRESOLVED_NO_ITEM_CODE,
    /** No service date was recorded - effective-dated matching cannot be verified, so no rate is guessed at. */
    UNRESOLVED_NO_SERVICE_DATE
}
