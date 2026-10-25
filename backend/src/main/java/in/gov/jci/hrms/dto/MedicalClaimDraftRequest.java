package in.gov.jci.hrms.dto;

/** MED-2: create a claim shell. dependentId is null for a self claim. */
public record MedicalClaimDraftRequest(Long dependentId) {
}
