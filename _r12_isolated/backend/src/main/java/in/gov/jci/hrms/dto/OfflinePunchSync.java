package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PunchType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Offline punch queue transport contract. At-least-once delivery from the device; the server processes each event idempotently by its client UUID. */
public final class OfflinePunchSync {

    private OfflinePunchSync() {
    }

    /** One queued event. The identity of the employee is NEVER in the event - it is the authenticated principal. No secret and no face image is part of an event. */
    public record Event(
            @NotNull @Size(max = 36) String clientUuid,
            @NotNull Instant punchTime,
            @NotNull PunchType punchType,
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude,
            @NotNull @PositiveOrZero @DecimalMax("100000") BigDecimal accuracyMeters,
            @Size(max = 100) String deviceId,
            Long deviceSequence,
            Integer utcOffsetMinutes,
            @Size(max = 12000) String faceProbe
    ) {
    }

    public record BatchRequest(@NotEmpty @Valid List<Event> events) {
    }

    /** {@code status}: ACCEPTED, DUPLICATE_IGNORED or REJECTED. {@code code} is stable and machine-readable. */
    public record EventResult(String clientUuid, String status, String code, Long punchId, LocalDate attendanceDate) {
    }

    /** {@code cacheAction}: NONE, REFRESH (re-fetch the identity cache) or WIPE (delete the local identity cache: device revoked / employee not in service). */
    public record BatchResponse(List<EventResult> results, int accepted, int duplicates, int rejected, String cacheAction) {
    }
}
