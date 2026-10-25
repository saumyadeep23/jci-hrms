package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /api/admin/users/{userId}/unlock body - reason is mandatory so every unlock is self-documenting in the audit trail. */
public record AccountUnlockRequest(@NotBlank String reason) {
}
