package in.gov.jci.hrms.dto;

/** Generic mandatory/optional-reason payload reused by return/reject/examination-note actions. */
public record MedicalClaimReasonRequest(String reason) {
}
