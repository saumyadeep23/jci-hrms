package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One chronological basic-pay event for an employee - Basic Pay Register's history drawer. */
public record BasicPayHistoryEntry(
        LocalDate eventDate,
        LocalDate effectiveDate,
        String eventLabel,
        BigDecimal oldBasicPay,
        BigDecimal revisedBasicPay,
        String sourceReference,
        String remarks
) {
}
