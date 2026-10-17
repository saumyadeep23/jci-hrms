package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

/** Authenticated password change; the caller's employee identity always comes from the session. */
public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword,
                                    @NotBlank String confirmPassword) {
}
