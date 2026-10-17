package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveSession;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record HistoricalHalfDayRhAuditResponse(
        Long applicationId,
        Long employeeId,
        String employeeCode,
        LocalDate rhDate,
        BigDecimal recordedDays,
        LeaveSession recordedSession,
        LeaveApplicationStatus status,
        boolean balanceCurrentlyIncludesDebit,
        BigDecimal currentRhUsedDays,
        BigDecimal currentRhReservedDays,
        List<String> relatedAttendanceOrLedgerEffects,
        String treatment
) { }
