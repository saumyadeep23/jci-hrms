package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** HR-wide, read-only daily-attendance decision used by the ALMS workbench. */
public record AttendanceHistoryReportRow(
        Long employeeId,
        String employeeCode,
        String employeeName,
        String officeName,
        LocalDate attendanceDate,
        LocalDateTime inTime,
        LocalDateTime outTime,
        BigDecimal totalWorkingHours,
        String detailStatus,
        String remarks,
        String resultSource,
        String unresolvedReason,
        boolean regularized
) { }
