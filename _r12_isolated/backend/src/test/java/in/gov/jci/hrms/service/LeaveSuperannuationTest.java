package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** The central below-board-level retirement calculation (58 years) and the residual-service arithmetic of Leave Not Due and Educational Leave - deterministic dates, no clock. */
class LeaveSuperannuationTest {
    private static LocalDate d(int y, int m, int day) { return LocalDate.of(y, m, day); }

    // ---- superannuation date ---------------------------------------------------------------------------------------------------------------------

    @Test void normalDob_retiresOnTheLastDayOfTheBirthdayMonth() {
        assertThat(LeaveSuperannuation.dateOf(d(1970, 6, 15))).isEqualTo(d(2028, 6, 30));
    }

    @Test void dobOnTheFirst_retiresOnTheLastDayOfThePrecedingMonth() {
        assertThat(LeaveSuperannuation.dateOf(d(1970, 6, 1))).isEqualTo(d(2028, 5, 31));
    }

    @Test void februaryMonthEnds_andLeapYears() {
        assertThat(LeaveSuperannuation.dateOf(d(1970, 2, 10))).as("2028 is a leap year: 29 February").isEqualTo(d(2028, 2, 29));
        assertThat(LeaveSuperannuation.dateOf(d(1971, 2, 10))).as("2029 is not: 28 February").isEqualTo(d(2029, 2, 28));
        assertThat(LeaveSuperannuation.dateOf(d(1972, 2, 29))).as("born on a leap day: the 58th birthday is in 2030, month end 28 February").isEqualTo(d(2030, 2, 28));
        assertThat(LeaveSuperannuation.dateOf(d(1970, 3, 1))).as("born on 1 March: the preceding month is February (leap 2028)").isEqualTo(d(2028, 2, 29));
        assertThat(LeaveSuperannuation.dateOf(d(1971, 3, 1))).isEqualTo(d(2029, 2, 28));
    }

    @Test void yearBoundary() {
        assertThat(LeaveSuperannuation.dateOf(d(1970, 12, 31))).isEqualTo(d(2028, 12, 31));
        assertThat(LeaveSuperannuation.dateOf(d(1970, 1, 1))).as("born on 1 January: retires on 31 December of the previous year").isEqualTo(d(2027, 12, 31));
        assertThat(LeaveSuperannuation.dateOf(d(1970, 12, 1))).isEqualTo(d(2028, 11, 30));
    }

    @Test void theApplicableAgeIsTheOnlyParameter() {
        assertThat(LeaveSuperannuation.dateOf(d(1970, 6, 15), 60)).isEqualTo(d(2030, 6, 30));
        assertThat(LeaveSuperannuation.BELOW_BOARD_AGE).isEqualTo(58);
    }

    // ---- completed months ------------------------------------------------------------------------------------------------------------------------

    @Test void completedMonths_zeroOneAndPartial_neverRoundedUp() {
        assertThat(LeaveSuperannuation.completedMonths(d(2028, 6, 1), d(2028, 6, 30))).as("same month: none completed").isZero();
        assertThat(LeaveSuperannuation.completedMonths(d(2028, 5, 30), d(2028, 6, 30))).as("exactly one month").isEqualTo(1);
        assertThat(LeaveSuperannuation.completedMonths(d(2028, 5, 31), d(2028, 6, 30))).as("30 days from 31 May is still a partial month").isZero();
        assertThat(LeaveSuperannuation.completedMonths(d(2028, 1, 15), d(2028, 6, 14))).as("4 months and 30 days: 4 completed").isEqualTo(4);
        assertThat(LeaveSuperannuation.completedMonths(d(2028, 1, 15), d(2028, 6, 15))).isEqualTo(5);
        assertThat(LeaveSuperannuation.completedMonths(d(2028, 7, 1), d(2028, 6, 30))).as("after retirement").isZero();
    }

    // ---- Leave Not Due ceiling -------------------------------------------------------------------------------------------------------------------

    @Test void lndCeiling_isFlooredOnlyAfterTheWholeFormula_neverIntegerDivisionFirst() {
        // 1 month -> 5/3 = 1.66 -> 1 ; 3 months -> 5 ; 4 -> 20/3 = 6.66 -> 6 ; 7 -> 35/3 = 11.66 -> 11 ; 2 -> 10/3 = 3.33 -> 3
        var dob = d(1970, 6, 15);                                      // retires 30-06-2028
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 5, 30)).maxAdmissibleLnd()).isEqualTo(1);
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 4, 30)).maxAdmissibleLnd()).isEqualTo(3);
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 3, 30)).maxAdmissibleLnd()).isEqualTo(5);
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 2, 29)).completedMonthsToSuperannuation()).isEqualTo(4);
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 2, 29)).maxAdmissibleLnd()).isEqualTo(6);
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2027, 11, 30)).maxAdmissibleLnd()).isEqualTo(11);
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 5, 30)).futureHplAccruable()).isEqualByComparingTo("1.666666");
        int months = 1;
        assertThat(months / 3 * 5).as("the trap (divide first): 0 - excluded by the implementation").isZero();
    }

    @Test void lndCeiling_zeroMonths_partialMonth_andNearRetirement() {
        var dob = d(1970, 6, 15);
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 6, 1)).maxAdmissibleLnd()).as("no completed month left").isZero();
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 5, 31)).completedMonthsToSuperannuation()).as("30 days: partial, not rounded up").isZero();
        assertThat(LeaveSuperannuation.lndCeiling(dob, d(2028, 7, 1)).maxAdmissibleLnd()).as("returns after retirement").isZero();
    }

    @Test void lndCeiling_threeHundredAndSixtyAbsoluteCap() {
        var dob = d(1970, 6, 15);                                      // retires 30-06-2028
        var atCap = LeaveSuperannuation.lndCeiling(dob, d(2010, 6, 30));   // 216 months x 5/3 = 360 exactly
        assertThat(atCap.completedMonthsToSuperannuation()).isEqualTo(216); assertThat(atCap.futureHplAccruableDays()).isEqualTo(360); assertThat(atCap.maxAdmissibleLnd()).isEqualTo(360);
        var below = LeaveSuperannuation.lndCeiling(dob, d(2010, 7, 30));   // 215 months -> floor(358.33) = 358
        assertThat(below.completedMonthsToSuperannuation()).isEqualTo(215); assertThat(below.maxAdmissibleLnd()).isEqualTo(358);
        var above = LeaveSuperannuation.lndCeiling(dob, d(2010, 5, 30));   // 217 months -> 361 accruable, capped at 360
        assertThat(above.completedMonthsToSuperannuation()).isEqualTo(217); assertThat(above.futureHplAccruableDays()).isEqualTo(361); assertThat(above.maxAdmissibleLnd()).isEqualTo(360);
    }

    @Test void lndCeiling_dobOnTheFirstUsesThePrecedingMonthEnd() {
        var normal = LeaveSuperannuation.lndCeiling(d(1970, 6, 15), d(2028, 1, 15));    // to 30-06-2028: 5 completed months
        var first = LeaveSuperannuation.lndCeiling(d(1970, 6, 1), d(2028, 1, 15));      // to 31-05-2028: 4 completed months
        assertThat(normal.completedMonthsToSuperannuation()).isEqualTo(5); assertThat(first.completedMonthsToSuperannuation()).isEqualTo(4);
        assertThat(first.superannuationDate()).isEqualTo(d(2028, 5, 31));
    }

    // ---- Educational Leave (Policy 6.3(b)) -------------------------------------------------------------------------------------------------------

    @Test void educational_residualServiceBoundaries() {
        var dob = d(1970, 6, 15);                                      // retires 30-06-2028
        assertThat(LeaveSuperannuation.residualServiceBelowThreeYears(dob, d(2024, 6, 30))).as("4 years of residual service").isFalse();
        assertThat(LeaveSuperannuation.residualServiceBelowThreeYears(dob, d(2025, 6, 30))).as("exactly 3 years").isFalse();
        assertThat(LeaveSuperannuation.residualServiceBelowThreeYears(dob, d(2025, 7, 1))).as("one day less than 3 years").isTrue();
        assertThat(LeaveSuperannuation.residualServiceBelowThreeYears(dob, d(2027, 1, 1))).isTrue();
    }

    @Test void educational_dobOnTheFirstShiftsTheBoundary() {
        var dob = d(1970, 6, 1);                                       // retires 31-05-2028
        assertThat(LeaveSuperannuation.residualServiceBelowThreeYears(dob, d(2025, 5, 31))).as("exactly 3 years").isFalse();
        assertThat(LeaveSuperannuation.residualServiceBelowThreeYears(dob, d(2025, 6, 1))).as("a day later: below 3 years").isTrue();
        assertThat(LeaveSuperannuation.residualServiceBelowThreeYears(d(1970, 6, 15), d(2025, 6, 1))).as("the same course end is fine for a 15 June birthday").isFalse();
    }
}
