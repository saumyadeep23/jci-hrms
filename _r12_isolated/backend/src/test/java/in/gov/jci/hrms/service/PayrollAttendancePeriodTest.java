package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The ONE payroll attendance period: 26th of the previous month through the 25th - never the calendar month. */
class PayrollAttendancePeriodTest {

    @Test
    void august2026_is_26July_to_25August() {
        PayrollAttendancePeriod p = PayrollAttendancePeriod.of(2026, 8);
        assertThat(p.start()).isEqualTo(LocalDate.of(2026, 7, 26));
        assertThat(p.end()).isEqualTo(LocalDate.of(2026, 8, 25));
        assertThat(p.days()).isEqualTo(31);
    }

    @Test
    void januaryCrossesTheYearBoundary() {
        PayrollAttendancePeriod p = PayrollAttendancePeriod.of(2027, 1);
        assertThat(p.start()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(p.end()).isEqualTo(LocalDate.of(2027, 1, 25));
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2026, 12, 26))).isEqualTo(p);
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2026, 12, 31))).isEqualTo(p);
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2027, 1, 1))).isEqualTo(p);
    }

    @Test
    void decemberEndsOn25Dec_andStartsOn26Nov() {
        PayrollAttendancePeriod p = PayrollAttendancePeriod.of(2026, 12);
        assertThat(p.start()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(p.end()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2026, 12, 25))).isEqualTo(p);
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2026, 12, 26)).cycleYear()).isEqualTo(2027);
    }

    @Test
    void februaryPeriodRunsFromJanuary26_andTheFollowingPeriodHandlesLeapYears() {
        PayrollAttendancePeriod feb = PayrollAttendancePeriod.of(2027, 2);
        assertThat(feb.start()).isEqualTo(LocalDate.of(2027, 1, 26));
        assertThat(feb.end()).isEqualTo(LocalDate.of(2027, 2, 25));
        assertThat(feb.days()).isEqualTo(31);
        assertThat(PayrollAttendancePeriod.of(2027, 3).days()).isEqualTo(28);   // 26-Feb-2027 .. 25-Mar-2027
        assertThat(PayrollAttendancePeriod.of(2028, 3).days()).isEqualTo(29);   // leap year: 26-Feb-2028 .. 25-Mar-2028 includes 29-Feb
        assertThat(PayrollAttendancePeriod.of(2028, 3).contains(LocalDate.of(2028, 2, 29))).isTrue();
    }

    @Test
    void the25thAndThe26thBelongToDifferentPeriods() {
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2026, 8, 25)).cycleMonth()).isEqualTo(8);
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2026, 8, 26)).cycleMonth()).isEqualTo(9);
    }

    @Test
    void aLeaveCrossingThe25th26th_touchesTwoPeriods_andIsClippedDateByDate() {
        LocalDate from = LocalDate.of(2026, 8, 24), to = LocalDate.of(2026, 8, 28);
        var periods = PayrollAttendancePeriod.overlapping(from, to);
        assertThat(periods).extracting(PayrollAttendancePeriod::cycleMonth).containsExactly(8, 9);
        LocalDate[] august = periods.get(0).clip(from, to);
        LocalDate[] september = periods.get(1).clip(from, to);
        assertThat(august).containsExactly(LocalDate.of(2026, 8, 24), LocalDate.of(2026, 8, 25));
        assertThat(september).containsExactly(LocalDate.of(2026, 8, 26), LocalDate.of(2026, 8, 28));
        assertThat(periods.get(0).clip(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 2))).isNull();
    }

    @Test
    void invalidMonthIsRejected() {
        assertThatThrownBy(() -> PayrollAttendancePeriod.of(2026, 13)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void payrollComputationServiceDerivesItsCycleFromThisSamePeriod() {
        var dates = new PayrollComputationService(null, null, null, null, null).deriveCycleDates(2027, 1);
        assertThat(dates.startDate()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(dates.endDate()).isEqualTo(LocalDate.of(2027, 1, 25));
    }
}
