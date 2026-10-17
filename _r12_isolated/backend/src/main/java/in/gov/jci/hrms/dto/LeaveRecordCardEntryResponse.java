package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record LeaveRecordCardEntryResponse(
        LocalDate date,
        BigDecimal deltaDays,
        String transactionType,
        String reason,
        String sanctioningAuthority,
        BigDecimal closingBalance,
        Long leaveApplicationId,
        Long ledgerEntryId
) { }
