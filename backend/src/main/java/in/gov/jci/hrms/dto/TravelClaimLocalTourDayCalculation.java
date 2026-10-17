package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One LOCAL_TOUR day's resolved local-tour entitlement (TA2, output #3 per day). */
public record TravelClaimLocalTourDayCalculation(
        LocalDate date,
        String state,
        String reason,
        Long policyRowId,
        BigDecimal minimumDistanceKm,
        BigDecimal distanceTravelledKm,
        BigDecimal dailyRate,
        BigDecimal eligibleAmount
) {}
