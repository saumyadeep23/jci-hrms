package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LeaveSession;
import in.gov.jci.hrms.entity.CommutedLeaveCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;

public record LeaveApplicationRequest(
        @NotNull Long employeeId,
        @NotNull Long leaveTypeId,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull @Positive BigDecimal totalDays,
        @NotBlank String reason,
        /** Optional - null/omitted means FULL_DAY. Only CL supports FIRST_HALF/SECOND_HALF (LeaveValidationService enforces that). */
        LeaveSession leaveSession,
        Boolean outstationIntent,
        Instant outstationDepartureAt,
        Instant outstationReturnAt,
        String outstationAddress,
        String outstationContact,
        CommutedLeaveCategory commutedCategory,
        Long medicalDocumentId,
        String medicalAuthority,
        LocalDate medicalDocumentDate,
        Long qualifyingParentLeaveId,
        /** Category-specific details required by the leave policy rules (see LeavePolicyService); optional for categories without rules. */
        java.util.Map<String, Object> categoryDetails
) {
    public LeaveApplicationRequest(Long employeeId, Long leaveTypeId, LocalDate startDate, LocalDate endDate,
            BigDecimal totalDays, String reason, LeaveSession leaveSession) {
        this(employeeId, leaveTypeId, startDate, endDate, totalDays, reason, leaveSession,
                false, null, null, null, null, null, null, null, null, null, null);
    }

    /** Pre-policy shape (no category details) kept for existing callers. */
    public LeaveApplicationRequest(Long employeeId, Long leaveTypeId, LocalDate startDate, LocalDate endDate, BigDecimal totalDays, String reason, LeaveSession leaveSession,
            Boolean outstationIntent, Instant outstationDepartureAt, Instant outstationReturnAt, String outstationAddress, String outstationContact,
            CommutedLeaveCategory commutedCategory, Long medicalDocumentId, String medicalAuthority, LocalDate medicalDocumentDate, Long qualifyingParentLeaveId) {
        this(employeeId, leaveTypeId, startDate, endDate, totalDays, reason, leaveSession, outstationIntent, outstationDepartureAt, outstationReturnAt, outstationAddress, outstationContact,
                commutedCategory, medicalDocumentId, medicalAuthority, medicalDocumentDate, qualifyingParentLeaveId, null);
    }
}
