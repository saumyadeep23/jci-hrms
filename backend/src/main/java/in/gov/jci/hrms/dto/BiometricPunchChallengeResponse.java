package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.ChallengeType;

import java.time.Instant;

public record BiometricPunchChallengeResponse(
        Long challengeId,
        String nonceBase64,
        ChallengeType challengeType,
        Instant expiresAt
) {
}
