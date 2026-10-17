package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.List;

public record LeaveRecordCardResponse(
        int year,
        Long leaveTypeId,
        String leaveTypeCode,
        String leaveTypeName,
        BigDecimal openingBalance,
        BigDecimal closingBalance,
        List<LeaveRecordCardEntryResponse> entries
) { }
