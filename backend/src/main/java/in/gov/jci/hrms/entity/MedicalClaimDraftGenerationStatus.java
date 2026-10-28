package in.gov.jci.hrms.entity;

/** MED-12A: terminal/in-flight status of one {@link MedicalClaimDraftGeneration} run. */
public enum MedicalClaimDraftGenerationStatus {
    PENDING,
    COMPLETED,
    UNAVAILABLE,
    FAILED
}
