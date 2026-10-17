package in.gov.jci.hrms.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;

/**
 * The pure arithmetic of JCI leave credits for eligible REGULAR employees. Everything is BigDecimal; nothing here reads a clock or a database.
 *
 * <ul>
 *   <li>EL: 15 days on 1 Jan / 1 Jul; a joiner mid-half-year gets 2.5 x the COMPLETED calendar months of service left in the half-year (a joining month counts only when DOJ is the 1st).</li>
 *   <li>HPL: 10 days on 1 Jan / 1 Jul; a mid-half-year joiner gets 5/3 x the completed months (exact policy arithmetic, posted at the ledger precision of 4 decimals).</li>
 *   <li>CL 8 / RH 2 per calendar year (non-accumulative Leave Card entitlements): a joiner gets annual x eligible calendar days from DOJ (the DOJ itself counts) through 31 Dec / days in
 *       that year (365 or 366), rounded to the NEAREST integer, HALF_UP.</li>
 * </ul>
 * The basis is ALWAYS the Date of Joining - never the date the Employee Code was generated.
 */
public final class LeaveCreditCalculator {

    public static final String POLICY_VERSION = "JCI-ALMS-CREDIT-2026.1";
    public static final BigDecimal CL_ANNUAL = new BigDecimal("8");
    public static final BigDecimal RH_ANNUAL = new BigDecimal("2");
    public static final BigDecimal EL_HALF = new BigDecimal("15");
    public static final BigDecimal HPL_HALF = new BigDecimal("10");
    /** Ledger precision (leave_ledger_entries.delta_days is numeric(8,4)). */
    static final int LEDGER_SCALE = 4;

    private LeaveCreditCalculator() {
    }

    public record HalfYear(int year, int half) {
        public LocalDate start() {
            return half == 1 ? LocalDate.of(year, 1, 1) : LocalDate.of(year, 7, 1);
        }

        public LocalDate end() {
            return half == 1 ? LocalDate.of(year, 6, 30) : LocalDate.of(year, 12, 31);
        }

        public String key() {
            return (half == 1 ? "JAN_JUN_" : "JUL_DEC_") + year;
        }

        public HalfYear next() {
            return half == 1 ? new HalfYear(year, 2) : new HalfYear(year + 1, 1);
        }
    }

    public static HalfYear halfYearOf(LocalDate date) {
        return new HalfYear(date.getYear(), date.getMonthValue() <= 6 ? 1 : 2);
    }

    public static String calendarYearKey(int year) {
        return "CY_" + year;
    }

    /** EL credit of the half-year for an employee joining on {@code doj} (the full 15 when DOJ is on/before the half-year start). */
    public static BigDecimal elCredit(LocalDate doj, HalfYear half) {
        return StatutoryLeaveAccrualService.creditFor("EL", doj, half.start()).setScale(LEDGER_SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal hplCredit(LocalDate doj, HalfYear half) {
        return StatutoryLeaveAccrualService.creditFor("HPL", doj, half.start()).setScale(LEDGER_SCALE, RoundingMode.HALF_UP);
    }

    /** Completed calendar months of service from DOJ to the end of the half-year (0 when DOJ is after the last month's 1st). */
    public static int completedMonths(LocalDate doj, HalfYear half) {
        if (!doj.isAfter(half.start())) {
            return 6;
        }
        LocalDate first = doj.getDayOfMonth() == 1 ? doj : doj.plusMonths(1).withDayOfMonth(1);
        if (first.isAfter(half.end())) {
            return 0;
        }
        return (int) ChronoUnit.MONTHS.between(first.withDayOfMonth(1), half.end().withDayOfMonth(1)) + 1;
    }

    /** CL / RH for the calendar year: a joiner in the year gets the day-based share, rounded to the nearest integer; earlier joiners the full annual entitlement. */
    public static BigDecimal leaveCardCredit(BigDecimal annual, LocalDate doj, int year) {
        if (doj.getYear() < year) {
            return annual.setScale(0, RoundingMode.UNNECESSARY);
        }
        if (doj.getYear() > year) {
            return BigDecimal.ZERO;
        }
        long eligibleDays = ChronoUnit.DAYS.between(doj, LocalDate.of(year, 12, 31)) + 1;
        return nearestInteger(annual.multiply(BigDecimal.valueOf(eligibleDays)).divide(BigDecimal.valueOf(Year.of(year).length()), 10, RoundingMode.HALF_UP));
    }

    /** Standard nearest-integer rounding of a non-negative entitlement: exactly .5 rounds up. */
    public static BigDecimal nearestInteger(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP);
    }

    public static long eligibleDaysInYear(LocalDate doj, int year) {
        return doj.getYear() > year ? 0 : doj.getYear() < year ? Year.of(year).length() : ChronoUnit.DAYS.between(doj, LocalDate.of(year, 12, 31)) + 1;
    }
}
