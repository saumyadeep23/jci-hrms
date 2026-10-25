package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AttendanceDetailStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The single derivation of a day's pay consequence: exactly one day split across payable / half-pay / unpaid, never guessed, and consuming (not redeciding) Leave's pay consequence. */
class DailyConsequenceTest {

    private static void assertSplit(DailyConsequence c, String payable, String unpaid, String half, String paidAbsence) {
        assertThat(c.resolved()).isTrue();
        assertThat(c.payable()).isEqualByComparingTo(payable);
        assertThat(c.unpaid()).isEqualByComparingTo(unpaid);
        assertThat(c.halfPay()).isEqualByComparingTo(half);
        assertThat(c.paidAbsence()).isEqualByComparingTo(paidAbsence);
        assertThat(c.payable().add(c.unpaid()).add(c.halfPay())).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void presentGraceHolidayWeekoffTourAreFullyPayable() {
        for (AttendanceDetailStatus s : new AttendanceDetailStatus[]{AttendanceDetailStatus.PRESENT, AttendanceDetailStatus.GRACE_APPLIED, AttendanceDetailStatus.HOLIDAY,
                AttendanceDetailStatus.WEEKOFF, AttendanceDetailStatus.WORKED_HOLIDAY, AttendanceDetailStatus.WORKED_WEEKOFF,
                AttendanceDetailStatus.ON_TOUR, AttendanceDetailStatus.REQUIRES_REGULARIZATION}) {
            assertSplit(DailyConsequence.resolve(s, null, false, false), "1", "0", "0", "0");
        }
    }

    @Test
    void anApprovedTourIsNeverAbsentOrLossOfPay() {
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.ON_TOUR, null, false, false), "1", "0", "0", "0");
    }

    @Test
    void absentIsUnpaid_halfDayAbsentIsHalfUnpaid() {
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.ABSENT, null, false, false), "0", "1", "0", "0");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.HALF_DAY_ABSENT, null, false, false), "0.5", "0.5", "0", "0");
    }

    @Test
    void fullDayLeaveFollowsLeavesOwnPayConsequence() {
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.ON_LEAVE, "PAID", false, false), "1", "0", "0", "1");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.ON_LEAVE, "SPECIAL_PAID", false, false), "1", "0", "0", "1");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.ON_LEAVE, "HALF_PAY", false, false), "0", "0", "1", "0");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.ON_LEAVE, "UNPAID", false, false), "0", "1", "0", "0");
    }

    @Test
    void anUnconfirmedLeavePayTreatmentIsUnresolvedNeverGuessed() {
        DailyConsequence c = DailyConsequence.resolve(AttendanceDetailStatus.ON_LEAVE, "PAY_TREATMENT_UNCONFIRMED", false, false);
        assertThat(c.resolved()).isFalse();
        assertThat(c.unresolvedReason()).isEqualTo("LEAVE_PAY_TREATMENT_UNCONFIRMED");
        assertThat(DailyConsequence.resolve(AttendanceDetailStatus.ON_LEAVE, null, false, false).resolved()).isFalse();
    }

    @Test
    void halfDayLeaveSplitsTheDay() {
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.HALF_DAY_PRESENT, "PAID", false, false), "1", "0", "0", "0.5");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.HALF_DAY_PRESENT, "UNPAID", false, false), "0.5", "0.5", "0", "0");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.HALF_DAY_PRESENT, "HALF_PAY", false, false), "0.5", "0", "0.5", "0");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.HALF_DAY_SHORT, "PAID", false, false), "0.5", "0.5", "0", "0.5");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.HALF_DAY_SHORT, "UNPAID", false, false), "0", "1", "0", "0");
    }

    @Test
    void aLatePenaltyCostsPayOnlyWhenItFellToLwpAndWasNotReversed_V115Net() {
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.UNAUTHORIZED_LATE, null, true, false), "0.5", "0.5", "0", "0");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.UNAUTHORIZED_LATE, null, false, false), "1", "0", "0", "0");   // CL/EL debit, or reversed: no salary effect
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.LATE_SHORT_HOURS, null, true, false), "0.5", "0.5", "0", "0");
    }

    @Test
    void missedPunchIsUnresolvedUntilRegularizationIsRejected_thenTheAbsenceStands() {
        DailyConsequence open = DailyConsequence.resolve(AttendanceDetailStatus.MISSED_PUNCH, null, false, false);
        assertThat(open.resolved()).isFalse();
        assertThat(open.unresolvedReason()).isEqualTo("MISSED_PUNCH");
        assertSplit(DailyConsequence.resolve(AttendanceDetailStatus.MISSED_PUNCH, null, false, true), "0", "1", "0", "0");
    }

    @Test
    void anOpenDayIsUnresolved() {
        assertThat(DailyConsequence.resolve(AttendanceDetailStatus.IN_PROGRESS, null, false, false).unresolvedReason()).isEqualTo("DAY_NOT_CLOSED");
    }

    @Test
    void theLegacyDefaultIsUsedOnlyForApplicationsWithoutAStoredConsequence() {
        assertThat(DailyConsequence.legacyDefault("LWP")).isEqualTo("UNPAID");
        assertThat(DailyConsequence.legacyDefault("HPL")).isEqualTo("HALF_PAY");
        assertThat(DailyConsequence.legacyDefault("CL")).isEqualTo("PAID");
    }

    @Test
    void notEmployedDaysCarryNothing_noManufacturedAbsence() {
        DailyConsequence c = DailyConsequence.notEmployed();
        assertThat(c.payable().add(c.unpaid()).add(c.halfPay())).isEqualByComparingTo("0");
    }
}
