package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One OUTSTATION day's resolved accommodation ceiling (TA2, output #4 per day).
 * {@code roomRentBasis = ACTUAL} always has {@code amountDeferredToTa3 = true} and a null
 * {@code ceilingAmount} - TA2 never manufactures an actual-expense amount.
 */
public record TravelClaimAccommodationDayCalculation(
        LocalDate date,
        String cityCategory,
        String state,
        String reason,
        Long policyRowId,
        String roomRentBasis,
        BigDecimal ceilingAmount,
        boolean amountDeferredToTa3
) {}
