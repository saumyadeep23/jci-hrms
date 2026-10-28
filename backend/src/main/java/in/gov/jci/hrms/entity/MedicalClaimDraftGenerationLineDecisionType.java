package in.gov.jci.hrms.entity;

/**
 * MED-12A: the employee's review outcome for one immutable {@link MedicalClaimDraftGenerationLine}.
 * The {@code RECONCILE_*} values exist only for the case where a new generation line's identity
 * key matches an already-materialized bill line but its content has changed since the original
 * acceptance (e.g. a re-extracted/corrected invoice) - never silently relinked or overwritten.
 */
public enum MedicalClaimDraftGenerationLineDecisionType {
    ACCEPT,
    EXCLUDE,
    RECONCILE_KEEP_EXISTING,
    RECONCILE_REPLACE,
    RECONCILE_ADD_SEPARATE
}
