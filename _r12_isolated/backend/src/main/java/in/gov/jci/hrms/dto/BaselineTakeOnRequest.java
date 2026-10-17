package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * POST /api/v1/admin/leave/baseline-takeon - opening balance verified against
 * the physical service book. EL has one authoritative unified balance; the
 * old encashable/enjoyable split is abolished (ALMS_UNIFIED_EL_RECONCILIATION).
 */
public record BaselineTakeOnRequest(
        @NotNull Long employeeId,
        @NotNull Long leaveTypeId,
        @NotNull LocalDate asOnDate,
        @NotNull @PositiveOrZero BigDecimal openingBalance,
        @Size(max = 50) String physicalServiceBookFolio,
        @Size(max = 100) String verificationOrderRef
) {
}
