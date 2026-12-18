package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * One resolution action against a PENDING_CLASSIFICATION bas_import_rows entry.
 * resolutionType is one of MANUAL_PUNCH, OFFICIAL_DUTY, CL, EL, COMMUTED, RH, CONFIRMED_ABSENT.
 * MANUAL_PUNCH needs at least one of manualInTime/manualOutTime. CL/EL/COMMUTED/RH resolve
 * against an existing approved leave record. OFFICIAL_DUTY records HR attendance evidence
 * with mandatory remarks and an optional approvalReference, without creating a tour.
 * remarks is mandatory for MANUAL_PUNCH, OFFICIAL_DUTY and
 * CONFIRMED_ABSENT; optional otherwise.
 */
public record BasPendingResolutionRequest(
        @NotNull String resolutionType,
        LocalDateTime manualInTime,
        LocalDateTime manualOutTime,
        String remarks,
        String approvalReference
) {
    public BasPendingResolutionRequest(String resolutionType, LocalDateTime manualInTime, LocalDateTime manualOutTime, String remarks) {
        this(resolutionType, manualInTime, manualOutTime, remarks, null);
    }
}
