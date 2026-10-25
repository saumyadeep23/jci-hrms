package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

/** email is trimmed/case-normalized before lookup (OfficialEmailValidator.normalize's convention); password is passed through byte-for-byte - never trimmed or normalized. */
public record LoginRequest(@NotBlank String email, @NotBlank String password, Double latitude, Double longitude, Double locationAccuracyMeters) {
}
