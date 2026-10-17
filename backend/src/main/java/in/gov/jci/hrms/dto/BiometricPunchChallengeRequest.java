package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PunchType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** POST /api/v1/attendance/biometric-punch/challenge - the first of the two mobile-app-only calls that together satisfy gate check #5. */
public record BiometricPunchChallengeRequest(
        @NotNull java.util.UUID sessionRef,
        @NotNull PunchType punchType,
        @NotBlank String deviceIdentifier
) {
}
