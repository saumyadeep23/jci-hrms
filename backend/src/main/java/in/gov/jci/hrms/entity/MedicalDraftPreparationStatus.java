package in.gov.jci.hrms.entity;

/**
 * MED-12A: preparation-flow checkpoint on {@link MedicalClaim}, independent of
 * {@link ReimbursementClaimStatus}/{@link MedicalPhysicalBillStatus}/{@link MedicalFinanceBillStatus}
 * (same "extra column, not a state in the main lifecycle" shape those already use). These are
 * preparation states only - they never gate or substitute for approval/payment status.
 */
public enum MedicalDraftPreparationStatus {
    /** Starting state: employee is uploading/identifying evidence, no generation attempted yet. */
    DOCUMENT_INTAKE,
    /** A generation run is currently in flight. */
    GENERATION_PENDING,
    /** The latest generation run completed cleanly (no warnings, no low-confidence lines). */
    GENERATED,
    /** The latest generation run completed but produced warnings/low-confidence lines, or zero lines. */
    GENERATION_REQUIRES_REVIEW,
    /** The latest generation run found no extraction provider available for any document. */
    GENERATION_UNAVAILABLE,
    /** The employee explicitly chose to prepare the draft manually. */
    MANUAL
}
