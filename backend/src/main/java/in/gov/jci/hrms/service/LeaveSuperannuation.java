package in.gov.jci.hrms.service;

import in.gov.jci.hrms.util.SuperannuationCalculator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * The ONE place where the Leave engine derives a retirement date and the residual-service arithmetic built on it (Leave Not Due ceiling, Educational Leave 3-year
 * rule). It reuses the project's authoritative calculator {@link SuperannuationCalculator#lastDayRuleAnniversary} - last calendar day of the month in which the
 * employee attains the age, or of the preceding month when born on the 1st - and only fixes the applicable age.
 *
 * CONFIRMED: below-board-level JCI employees covered by the Leave Policy retire at 58 years. Board-level employees (60 / 5-year term) are outside this policy; the
 * persisted {@code employee_superannuation_details.superannuation_date} (DB trigger) yields the same date for every non-Director, so nothing is overridden here.
 * Pure date arithmetic (LocalDate): no time zone, no timestamps. A different age for another employee category can later be supplied through {@link #dateOf(LocalDate, int)}.
 */
public final class LeaveSuperannuation {
    /** Superannuation age of below-board-level JCI employees (Leave Policy BRS). */
    public static final int BELOW_BOARD_AGE = 58;
    /** Absolute ceiling of Leave Not Due in the entire service (Policy 4.2.5(a)(vi)). */
    public static final int LND_ABSOLUTE_CAP_DAYS = 360;

    private LeaveSuperannuation() { }

    public static LocalDate dateOf(LocalDate dateOfBirth) { return dateOf(dateOfBirth, BELOW_BOARD_AGE); }

    public static LocalDate dateOf(LocalDate dateOfBirth, int age) { return SuperannuationCalculator.lastDayRuleAnniversary(dateOfBirth, age); }

    /** COMPLETED calendar months from {@code from} to {@code to} ({@link ChronoUnit#MONTHS}: a partial month is never rounded up); 0 when {@code from} is after {@code to}. */
    public static long completedMonths(LocalDate from, LocalDate to) { return from.isAfter(to) ? 0 : ChronoUnit.MONTHS.between(from, to); }

    /**
     * Leave Not Due ceiling: min(360, floor(completedMonthsToSuperannuation x 5 / 3)). The floor is taken only after the whole product / quotient is formed (exact integer
     * arithmetic - months x 5 is multiplied first, then floor-divided by 3 - never a floating point number).
     */
    public record LndCeiling(LocalDate superannuationDate, LocalDate returnFromLeaveDate, long completedMonthsToSuperannuation, BigDecimal futureHplAccruable,
                             long futureHplAccruableDays, long maxAdmissibleLnd) { }

    public static LndCeiling lndCeiling(LocalDate dateOfBirth, LocalDate returnFromLeaveDate) {
        LocalDate superannuation = dateOf(dateOfBirth);
        long months = completedMonths(returnFromLeaveDate, superannuation);
        long accruableDays = Math.floorDiv(months * 5, 3);
        BigDecimal accruable = BigDecimal.valueOf(months * 5).divide(BigDecimal.valueOf(3), 6, RoundingMode.DOWN);
        return new LndCeiling(superannuation, returnFromLeaveDate, months, accruable, accruableDays, Math.min(LND_ABSOLUTE_CAP_DAYS, accruableDays));
    }

    /** Educational Leave, Policy 6.3(b): NOT admissible when the employee is due to retire within 3 years of the course end - exactly 3 years of residual service is allowed. */
    public static boolean residualServiceBelowThreeYears(LocalDate dateOfBirth, LocalDate courseEndDate) {
        return courseEndDate.plusYears(3).isAfter(dateOf(dateOfBirth));
    }
}
