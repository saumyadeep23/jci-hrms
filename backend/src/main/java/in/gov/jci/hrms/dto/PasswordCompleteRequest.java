package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

/** Backs both POST /api/public/password/complete call sites (initial setup and reset - the token itself carries which purpose it is). password/confirmPassword are never trimmed - see PasswordPolicy. */
public record PasswordCompleteRequest(@NotBlank String token, @NotBlank String password, @NotBlank String confirmPassword) {
}
