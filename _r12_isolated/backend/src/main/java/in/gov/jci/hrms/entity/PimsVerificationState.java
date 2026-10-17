package in.gov.jci.hrms.entity;

/**
 * Migrated-data lifecycle per domain. PENDING is the absence of a verification row (migration/import never implies
 * HR verification); IN_PROGRESS and VERIFIED_LOCKED are persisted. VERIFIED_LOCKED is terminal.
 */
public enum PimsVerificationState {
    PENDING,
    IN_PROGRESS,
    VERIFIED_LOCKED
}
