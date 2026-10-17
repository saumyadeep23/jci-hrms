package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PunchType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The caller is ALWAYS the authenticated principal (JWT employee_id claim). {@code employeeId} is not identity: a client may echo its own id, but a value that differs from the
 * principal's is rejected with 403 - there is no on-behalf path on this endpoint.
 *
 * {@code clientUuid} is the stable idempotency key (a retry after a timeout carries the same one and gets the original punch back). {@code faceProbe} is an embedding
 * (base64 float32) produced on the device - never an image - and is never stored or logged. {@code deviceId} is the device identifier registered through the device registry;
 * it is validated against the authenticated employee's registrations, never trusted as supplied.
 */
public record MobilePunchRequest(
        Long employeeId,
        @NotNull Instant punchTime,
        @NotNull PunchType punchType,
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude,
        // Technical evidence ceiling, not an inside/outside-geofence or HR attendance policy.
        @NotNull @PositiveOrZero @DecimalMax("100000") BigDecimal accuracyMeters,
        @Size(max = 100) String deviceId,
        @Size(max = 255) String photoS3Key,
        @Size(max = 36) String clientUuid,
        Long deviceSequence,
        Integer utcOffsetMinutes,
        @Size(max = 12000) String faceProbe
) {

    /** Compatibility constructor for callers that carry none of the engine evidence fields. */
    public MobilePunchRequest(Long employeeId, Instant punchTime, PunchType punchType, BigDecimal latitude, BigDecimal longitude,
                              BigDecimal accuracyMeters, String deviceId, String photoS3Key) {
        this(employeeId, punchTime, punchType, latitude, longitude, accuracyMeters, deviceId, photoS3Key, null, null, null, null);
    }
}
