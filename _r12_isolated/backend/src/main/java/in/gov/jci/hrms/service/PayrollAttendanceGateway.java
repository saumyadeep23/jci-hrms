package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.AttendancePeriodNotFinalisedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * THE Payroll -> Attendance contract. Payroll asks this gateway for the payable / unpaid / half-pay / authorised-paid-absence days of an employee for a date range and receives
 * figures read ONLY from the immutable FINALISED snapshot (attendance_period_snapshot_days). It never sees punches, shifts, lateness, holidays, weekly offs, leave balances or
 * condonation - all of that was decided by Attendance / Leave before finalisation.
 *
 * FAIL CLOSED: if any payroll attendance period touched by the range has no active FINALISED snapshot, or the snapshot has no row for one of the employee's days, the call fails with
 * AttendancePeriodNotFinalisedException (ATTENDANCE_PERIOD_NOT_FINALISED). There is NO fallback to raw daily rows, punches or leave data.
 *
 * Payroll owns the money: rates, proration and applying these day counts. It does not own the decision of what a day is.
 */
@Service
@Transactional(readOnly = true)
public class PayrollAttendanceGateway {

    public record Figures(int days, BigDecimal payableDays, BigDecimal unpaidDays, BigDecimal halfPayDays, BigDecimal paidAbsenceDays, List<Integer> snapshotVersions) {
    }

    private final JdbcTemplate jdbc;

    public PayrollAttendanceGateway(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Figures figures(Long employeeId, LocalDate from, LocalDate to) {
        int days = 0;
        BigDecimal payable = BigDecimal.ZERO, unpaid = BigDecimal.ZERO, half = BigDecimal.ZERO, paidAbsence = BigDecimal.ZERO;
        List<Integer> versions = new ArrayList<>();
        for (PayrollAttendancePeriod period : PayrollAttendancePeriod.overlapping(from, to)) {
            LocalDate[] clip = period.clip(from, to);
            if (clip == null) {
                continue;
            }
            List<Map<String, Object>> active = jdbc.queryForList("SELECT id, version FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? AND status = 'FINALISED'",
                    period.cycleYear(), period.cycleMonth());
            if (active.isEmpty()) {
                throw new AttendancePeriodNotFinalisedException("payroll attendance period " + period.label() + " has no finalised attendance snapshot");
            }
            Map<String, Object> sums = jdbc.queryForMap("SELECT COUNT(*) AS n, COALESCE(SUM(payable_days),0) AS p, COALESCE(SUM(unpaid_days),0) AS u, COALESCE(SUM(half_pay_days),0) AS h, "
                            + "COALESCE(SUM(paid_absence_days),0) AS a FROM attendance_period_snapshot_days WHERE finalisation_id = ? AND employee_id = ? AND attendance_date BETWEEN ? AND ?",
                    active.get(0).get("id"), employeeId, java.sql.Date.valueOf(clip[0]), java.sql.Date.valueOf(clip[1]));
            int expected = (int) (clip[1].toEpochDay() - clip[0].toEpochDay()) + 1;
            int n = ((Number) sums.get("n")).intValue();
            if (n != expected) {
                throw new AttendancePeriodNotFinalisedException("the finalised snapshot of " + period.label() + " has " + n + " of the " + expected
                        + " day(s) requested for this employee - the employee is not part of the finalised attendance");
            }
            days += n;
            payable = payable.add((BigDecimal) sums.get("p"));
            unpaid = unpaid.add((BigDecimal) sums.get("u"));
            half = half.add((BigDecimal) sums.get("h"));
            paidAbsence = paidAbsence.add((BigDecimal) sums.get("a"));
            versions.add(((Number) active.get(0).get("version")).intValue());
        }
        if (days == 0) {
            throw new AttendancePeriodNotFinalisedException("no attendance period covers " + from + ".." + to);
        }
        return new Figures(days, payable, unpaid, half, paidAbsence, versions);
    }

    /** Days Payroll must treat as loss of pay (unpaid). Half-pay days are reported separately in {@link Figures#halfPayDays()} and are NOT converted here. */
    public BigDecimal lossOfPayDays(Long employeeId, LocalDate from, LocalDate to) {
        return figures(employeeId, from, to).unpaidDays();
    }

    /**
     * Marks the period's active snapshot as consumed by Payroll (idempotent). From this moment a later change to that period can only produce PAYROLL_CORRECTION_REQUIRED; the period
     * can no longer be reopened. Open ADJUSTMENT_REQUIRED requirements raised before the consumption are upgraded, because Payroll consumed the old amounts.
     */
    @Transactional
    public void markConsumed(int cycleYear, int cycleMonth, String reference) {
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", rs -> { }, AttendancePeriodService.LOCK_NAMESPACE, cycleYear * 100 + cycleMonth);
        List<Map<String, Object>> active = jdbc.queryForList("SELECT id, payroll_consumed_at FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? AND status = 'FINALISED'",
                cycleYear, cycleMonth);
        if (active.isEmpty()) {
            throw new AttendancePeriodNotFinalisedException("payroll attendance period " + PayrollAttendancePeriod.of(cycleYear, cycleMonth).label() + " has no finalised attendance snapshot");
        }
        if (active.get(0).get("payroll_consumed_at") != null) {
            return;
        }
        Object id = active.get(0).get("id");
        jdbc.update("UPDATE attendance_period_finalisations SET payroll_consumed_at = now(), payroll_consumed_ref = ? WHERE id = ? AND payroll_consumed_at IS NULL", reference, id);
        jdbc.update("UPDATE attendance_correction_requirements SET status = 'PAYROLL_CORRECTION_REQUIRED', payroll_consumed = true, updated_at = now() WHERE finalisation_id = ? AND status = 'ADJUSTMENT_REQUIRED'", id);
    }

    /** Open canonical adjustments for an employee in a period (what Payroll must apply or waive). */
    public List<Map<String, Object>> openAdjustments(Long employeeId, int cycleYear, int cycleMonth) {
        return jdbc.queryForList("SELECT attendance_date, reasons, status, snapshot_payable, snapshot_unpaid, snapshot_half_pay, current_payable, current_unpaid, current_half_pay "
                + "FROM attendance_correction_requirements WHERE employee_id = ? AND cycle_year = ? AND cycle_month = ? AND status IN ('ADJUSTMENT_REQUIRED','PAYROLL_CORRECTION_REQUIRED') "
                + "ORDER BY attendance_date", employeeId, cycleYear, cycleMonth);
    }
}
