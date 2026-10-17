package in.gov.jci.hrms.service;

import in.gov.jci.hrms.service.LeaveCreditCalculator.HalfYear;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The pure JCI new-joiner / annual credit arithmetic. The entitlement basis is ALWAYS the Date of Joining (the calculator has no other date input). */
class LeaveCreditCalculatorTest {

    private static Map<String, BigDecimal> credits(LocalDate doj) {
        return LeaveInitialCreditService.initialEntitlements(doj);
    }

    private static void assertCredits(LocalDate doj, String el, String hpl, String cl, String rh) {
        HalfYear h = LeaveCreditCalculator.halfYearOf(doj);
        String cy = LeaveCreditCalculator.calendarYearKey(doj.getYear());
        Map<String, BigDecimal> c = credits(doj);
        assertThat(c.get("EL|" + h.key())).as("EL " + doj).isEqualByComparingTo(el);
        assertThat(c.get("HPL|" + h.key())).as("HPL " + doj).isEqualByComparingTo(hpl);
        assertThat(c.get("CL|" + cy)).as("CL " + doj).isEqualByComparingTo(cl);
        assertThat(c.get("RH|" + cy)).as("RH " + doj).isEqualByComparingTo(rh);
    }

    // ---- the 20-September acceptance case ----

    @Test
    void doj20Sep2026_el7_5_hpl5_clAndRhFromTheDayBasedFormula() {
        LocalDate doj = LocalDate.of(2026, 9, 20);
        assertThat(LeaveCreditCalculator.completedMonths(doj, LeaveCreditCalculator.halfYearOf(doj))).isEqualTo(3);   // Oct, Nov, Dec - September is not a completed month
        assertThat(LeaveCreditCalculator.eligibleDaysInYear(doj, 2026)).isEqualTo(103);                                  // 20-Sep .. 31-Dec inclusive: 11 + 31 + 30 + 31
        // independent restatement of the policy: nearest integer of annual x days / 365
        long expectedCl = Math.round(8 * 103 / 365.0), expectedRh = Math.round(2 * 103 / 365.0);
        assertCredits(doj, "7.5", "5", String.valueOf(expectedCl), String.valueOf(expectedRh));
        assertCredits(doj, "7.5", "5", "2", "1");   // the literal acceptance values
        System.out.println("ACCEPTANCE DOJ 20-09-2026: EL=" + credits(doj).get("EL|JUL_DEC_2026").stripTrailingZeros().toPlainString() + " HPL=" + credits(doj).get("HPL|JUL_DEC_2026").stripTrailingZeros().toPlainString()
                + " CL=" + credits(doj).get("CL|CY_2026") + " RH=" + credits(doj).get("RH|CY_2026"));
    }

    @Test
    void doj01Sep2026_septemberIsACompletedMonth_el10_hplExactly20Over3() {
        LocalDate doj = LocalDate.of(2026, 9, 1);
        assertThat(LeaveCreditCalculator.completedMonths(doj, LeaveCreditCalculator.halfYearOf(doj))).isEqualTo(4);
        Map<String, BigDecimal> c = credits(doj);
        assertThat(c.get("EL|JUL_DEC_2026")).isEqualByComparingTo("10");
        // 4 x 5/3 = 6.6666..., preserved at the ledger precision of 4 decimals (never truncated to 6.66 or 6.6)
        assertThat(c.get("HPL|JUL_DEC_2026")).isEqualByComparingTo("6.6667");
    }

    @Test
    void doj02Sep2026_septemberIsNotACompletedMonth() {
        assertCredits(LocalDate.of(2026, 9, 2), "7.5", "5", String.valueOf(Math.round(8 * 121 / 365.0)), String.valueOf(Math.round(2 * 121 / 365.0)));
    }

    @Test
    void doj01Jul2026_fullHalfYear_singleCredit() {
        LocalDate doj = LocalDate.of(2026, 7, 1);
        assertThat(LeaveCreditCalculator.completedMonths(doj, LeaveCreditCalculator.halfYearOf(doj))).isEqualTo(6);
        assertCredits(doj, "15", "10", "4", "1");   // 8 x 184/365 = 4.03 ; 2 x 184/365 = 1.008
    }

    @Test
    void doj20Jul2026_isNotBackPostedAsAFullRegularCredit() {
        LocalDate doj = LocalDate.of(2026, 7, 20);
        assertThat(LeaveCreditCalculator.completedMonths(doj, LeaveCreditCalculator.halfYearOf(doj))).isEqualTo(5);   // Aug..Dec
        assertCredits(doj, "12.5", "8.3333", "4", "1");
    }

    @Test
    void doj01Jan2027_fullYearEntitlement() {
        assertCredits(LocalDate.of(2027, 1, 1), "15", "10", "8", "2");
    }

    @Test
    void doj31Dec2026_noCompletedMonthLeft_elAndHplZero_clRhOneDayShare() {
        LocalDate doj = LocalDate.of(2026, 12, 31);
        assertThat(LeaveCreditCalculator.completedMonths(doj, LeaveCreditCalculator.halfYearOf(doj))).isZero();
        assertCredits(doj, "0", "0", "0", "0");   // 8 x 1/365 = 0.02 and 2 x 1/365 = 0.005 round to 0
    }

    @Test
    void earlierJoinerGetsTheFullAnnualLeaveCardEntitlement() {
        assertThat(LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.CL_ANNUAL, LocalDate.of(2015, 3, 3), 2027)).isEqualByComparingTo("8");
        assertThat(LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.RH_ANNUAL, LocalDate.of(2015, 3, 3), 2027)).isEqualByComparingTo("2");
        assertThat(LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.CL_ANNUAL, LocalDate.of(2028, 1, 1), 2027)).isEqualByComparingTo("0");
    }

    // ---- rounding and denominator ----

    @Test
    void nearestIntegerRoundsExactlyHalfUp() {
        assertThat(LeaveCreditCalculator.nearestInteger(new BigDecimal("0.5"))).isEqualByComparingTo("1");
        assertThat(LeaveCreditCalculator.nearestInteger(new BigDecimal("1.4999"))).isEqualByComparingTo("1");
        assertThat(LeaveCreditCalculator.nearestInteger(new BigDecimal("2.5"))).isEqualByComparingTo("3");
        assertThat(LeaveCreditCalculator.nearestInteger(new BigDecimal("0.4999"))).isEqualByComparingTo("0");
        assertThat(LeaveCreditCalculator.nearestInteger(new BigDecimal("2.5000000000")).scale()).isZero();
    }

    @Test
    void leapYearUses366AsTheDenominator() {
        // 274 eligible days: RH = 2 x 274/365 = 1.5014 -> 2 in a common year, but 2 x 274/366 = 1.4973 -> 1 in a leap year
        LocalDate commonYearDoj = LocalDate.of(2027, 4, 2);
        LocalDate leapYearDoj = LocalDate.of(2028, 4, 2);
        assertThat(LeaveCreditCalculator.eligibleDaysInYear(commonYearDoj, 2027)).isEqualTo(274);
        assertThat(LeaveCreditCalculator.eligibleDaysInYear(leapYearDoj, 2028)).isEqualTo(274);
        assertThat(LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.RH_ANNUAL, commonYearDoj, 2027)).isEqualByComparingTo("2");
        assertThat(LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.RH_ANNUAL, leapYearDoj, 2028)).isEqualByComparingTo("1");
    }

    @Test
    void theDateOfJoiningItselfCountsAsAnEligibleDay() {
        assertThat(LeaveCreditCalculator.eligibleDaysInYear(LocalDate.of(2026, 12, 31), 2026)).isEqualTo(1);
        assertThat(LeaveCreditCalculator.eligibleDaysInYear(LocalDate.of(2026, 1, 1), 2026)).isEqualTo(365);
        assertThat(LeaveCreditCalculator.eligibleDaysInYear(LocalDate.of(2028, 1, 1), 2028)).isEqualTo(366);
    }

    @Test
    void halfYearPeriodKeysAreStable() {
        assertThat(LeaveCreditCalculator.halfYearOf(LocalDate.of(2026, 6, 30)).key()).isEqualTo("JAN_JUN_2026");
        assertThat(LeaveCreditCalculator.halfYearOf(LocalDate.of(2026, 7, 1)).key()).isEqualTo("JUL_DEC_2026");
        assertThat(LeaveCreditCalculator.halfYearOf(LocalDate.of(2026, 12, 31)).next().key()).isEqualTo("JAN_JUN_2027");
    }

    @Test
    void everyCalendarDayOfAYearYieldsAnIntegerClAndRhWithinTheAnnualCap() {
        for (LocalDate d = LocalDate.of(2028, 1, 1); d.getYear() == 2028; d = d.plusDays(1)) {
            BigDecimal cl = LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.CL_ANNUAL, d, 2028);
            BigDecimal rh = LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.RH_ANNUAL, d, 2028);
            assertThat(cl.scale()).isZero();
            assertThat(cl).isBetween(BigDecimal.ZERO, LeaveCreditCalculator.CL_ANNUAL);
            assertThat(rh).isBetween(BigDecimal.ZERO, LeaveCreditCalculator.RH_ANNUAL);
        }
    }
}
