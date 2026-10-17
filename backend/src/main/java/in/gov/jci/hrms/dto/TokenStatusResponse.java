package in.gov.jci.hrms.dto;

/** status: VALID | EXPIRED | USED | INVALID. purpose is null when status is INVALID (nothing to report a purpose for). */
public record TokenStatusResponse(String status, String purpose) {
}
