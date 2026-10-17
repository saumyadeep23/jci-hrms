package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PunchType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One punch as the engine sees it, whether it came from an online call or an offline sync. It carries NO employee identity: the employee is always the authenticated
 * principal, supplied separately by the caller. {@code faceProbe} is an embedding (never an image) and is never persisted or logged.
 */
public record PunchSubmission(
        UUID clientUuid,
        Instant punchTime,
        PunchType punchType,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal accuracyMeters,
        String deviceId,
        String photoS3Key,
        Long deviceSequence,
        Integer utcOffsetMinutes,
        String faceProbe
) {
}
