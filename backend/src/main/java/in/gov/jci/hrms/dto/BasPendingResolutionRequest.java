package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * One resolution action against a PENDING_CLASSIFICATION bas_import_rows entry.
 * resolutionType is one of MANUAL_PUNCH, OFFICIAL_DUTY, CL, EL, COMMUTED, RH, CONFIRMED_ABSENT.
 * MANUAL_PUNCH needs at least one of manualInTime/manualOutTime. OFFICIAL_DUTY/CL/EL/COMMUTED/RH resolve
 * against an EXISTING approved tour/leave record for the employee-date - none is created here.
 * remarks is mandatory for MANUAL_PUNCH (an HR-entered override of missing device evidence) and
 * CONFIRMED_ABSENT; optional otherwise.
 */
public record BasPendingResolutionRequest(
        @NotNull String resolutionType,
        LocalDateTime manualInTime,
        LocalDateTime manualOutTime,
        String remarks
) { }
