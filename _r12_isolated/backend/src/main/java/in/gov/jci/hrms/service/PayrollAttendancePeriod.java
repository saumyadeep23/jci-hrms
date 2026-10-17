package in.gov.jci.hrms.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * THE payroll attendance period: the 26th of the previous month through the 25th of the payroll month (August 2026 = 26-Jul-2026 .. 25-Aug-2026). It is never a calendar
 * month. Every module (Attendance, Leave, Payroll, late-condonation cycles, controllers) derives the period from here, never by its own arithmetic.
 *
 * {@code cycleYear/cycleMonth} name the period by the month its 25th falls in - so 26-Dec-2026 belongs to the January 2027 period.
 */
public record PayrollAttendancePeriod(int cycleYear, int cycleMonth, LocalDate start, LocalDate end) {

    public static final int CUTOFF_DAY = 25;
    public static final int START_DAY = CUTOFF_DAY + 1;

    public PayrollAttendancePeriod {
        if (cycleMonth < 1 || cycleMonth > 12) {
            throw new IllegalArgumentException("Invalid payroll month: " + cycleMonth);
        }
    }

    public static PayrollAttendancePeriod of(int cycleYear, int cycleMonth) {
        if (cycleMonth < 1 || cycleMonth > 12) {
            throw new IllegalArgumentException("Invalid payroll month: " + cycleMonth);
        }
        LocalDate end = LocalDate.of(cycleYear, cycleMonth, CUTOFF_DAY);
        LocalDate start = end.minusMonths(1).withDayOfMonth(START_DAY);
        return new PayrollAttendancePeriod(cycleYear, cycleMonth, start, end);
    }

    /** The period a date belongs to: the 26th onward already belongs to NEXT month's period. */
    public static PayrollAttendancePeriod containing(LocalDate date) {
        YearMonth cycle = date.getDayOfMonth() >= START_DAY ? YearMonth.from(date).plusMonths(1) : YearMonth.from(date);
        return of(cycle.getYear(), cycle.getMonthValue());
    }

    /** Every period touched by [from, to], in order (a leave crossing the 25th/26th touches two). */
    public static List<PayrollAttendancePeriod> overlapping(LocalDate from, LocalDate to) {
        List<PayrollAttendancePeriod> periods = new ArrayList<>();
        PayrollAttendancePeriod p = containing(from);
        while (!p.start().isAfter(to)) {
            periods.add(p);
            YearMonth next = YearMonth.of(p.cycleYear(), p.cycleMonth()).plusMonths(1);
            p = of(next.getYear(), next.getMonthValue());
        }
        return periods;
    }

    public boolean contains(LocalDate date) {
        return !date.isBefore(start) && !date.isAfter(end);
    }

    public int days() {
        return (int) (end.toEpochDay() - start.toEpochDay()) + 1;
    }

    /** The slice of [from, to] that lies inside this period (null when disjoint). */
    public LocalDate[] clip(LocalDate from, LocalDate to) {
        LocalDate s = from.isBefore(start) ? start : from;
        LocalDate e = to.isAfter(end) ? end : to;
        return s.isAfter(e) ? null : new LocalDate[]{s, e};
    }

    public String label() {
        return String.format("%04d-%02d (%s..%s)", cycleYear, cycleMonth, start, end);
    }
}
