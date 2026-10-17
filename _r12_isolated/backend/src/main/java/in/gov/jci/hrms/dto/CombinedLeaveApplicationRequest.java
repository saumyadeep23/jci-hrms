package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LeaveSession;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.Instant;

/**
 * POST /api/leave-applications/combined - a CL+RH pair submitted together
 * (CombinedLeaveApplicationService): a full-day contiguous prefix/suffix
 * (rhDate immediately before/after the CL span). rhHolidayId
 * is the specific holidays row (holiday_type = RESTRICTED) being observed.
 */
public record CombinedLeaveApplicationRequest(
        @NotNull Long clLeaveTypeId,
        @NotNull LocalDate clStartDate,
        @NotNull LocalDate clEndDate,
        LeaveSession clSession,
        @NotNull Long rhLeaveTypeId,
        @NotNull LocalDate rhDate,
        LeaveSession rhSession,
        @NotNull Long rhHolidayId,
        @NotBlank String reason,
        Boolean outstationIntent,
        Instant outstationDepartureAt,
        Instant outstationReturnAt,
        String outstationAddress,
        String outstationContact
) {
}
