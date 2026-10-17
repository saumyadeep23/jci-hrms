package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Employee portal: add or update the employee-claimed DA amount for one tour date (TA3). */
public record TravelClaimDaClaimLineRequest(
        LocalDate tourDate,
        BigDecimal claimedAmount
) {}
