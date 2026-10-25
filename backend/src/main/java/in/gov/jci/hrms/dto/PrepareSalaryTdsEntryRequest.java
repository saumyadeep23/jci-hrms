package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/** adjustedAmount/reason both null or both absent means "no adjustment - confirm the calculated amount as-is." Supplying one without the other is rejected. */
public record PrepareSalaryTdsEntryRequest(BigDecimal adjustedAmount, String reason) {
}
