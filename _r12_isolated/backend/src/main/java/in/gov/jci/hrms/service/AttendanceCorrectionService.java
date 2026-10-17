package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.DailyAttendance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * THE single canonical correction / adjustment requirement. When the attendance or leave truth of a day inside a FINALISED payroll period changes afterwards - a late offline
 * punch, a regularization, a cancelled or converted sanctioned leave, a V115 condonation reversal, a roster correction - the frozen snapshot is never touched. Instead exactly one
 * row per (finalisation, employee, date) records the frozen amounts, the new authoritative amounts and every reason that contributed.
 *
 *  - period NOT yet consumed by Payroll -> ADJUSTMENT_REQUIRED (an authorised reopen + re-finalise supersedes it, or Payroll absorbs the delta);
 *  - period consumed by Payroll        -> PAYROLL_CORRECTION_REQUIRED (Payroll must apply an adjustment; nothing is silently rewritten).
 * A change that leaves the day's amounts identical needs no correction. If a later change brings the day back to the frozen amounts the requirement is marked NO_LONGER_REQUIRED.
 * The Leave-owned records (leave_payroll_adjustment_requirements, leave_advance_recovery_requirements) keep their own PAYROLL_INTEGRATION_PENDING lifecycle; Leave conversion
 * additionally raises this canonical requirement for every finalised day it touches (see {@link #raiseForLeaveChange}).
 */
@Service
@Transactional(readOnly = true)
public class AttendanceCorrectionService {

    private final JdbcTemplate jdbc;
    private final AttendanceAuditService auditService;

    public AttendanceCorrectionService(JdbcTemplate jdbc, AttendanceAuditService auditService) {
        this.jdbc = jdbc;
        this.auditService = auditService;
    }

    /** Compares the freshly evaluated day with the frozen snapshot of its period (if the period is finalised) and raises / refreshes / clears the requirement. */
    @Transactional
    public void onDailyResult(DailyAttendance daily, String reason) {
        LocalDate date = daily.getAttendanceDate();
        Long employeeId = daily.getEmployee().getId();
        PayrollAttendancePeriod period = PayrollAttendancePeriod.containing(date);
        // SHARED period lock: finalisation / reopen / payroll consumption hold it EXCLUSIVELY, so a change racing them either finishes first (and is in the snapshot) or waits and
        // is then compared with the committed snapshot - it can never fall between the two.
        jdbc.query("SELECT pg_advisory_xact_lock_shared(?, ?)", rs -> { }, AttendancePeriodService.LOCK_NAMESPACE, period.cycleYear() * 100 + period.cycleMonth());
        List<Map<String, Object>> active = jdbc.queryForList("SELECT id, payroll_consumed_at FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? AND status = 'FINALISED'",
                period.cycleYear(), period.cycleMonth());
        if (active.isEmpty()) {
            return;
        }
        long finalisationId = ((Number) active.get(0).get("id")).longValue();
        boolean consumed = active.get(0).get("payroll_consumed_at") != null;

        List<Map<String, Object>> frozen = jdbc.queryForList("SELECT payable_days, unpaid_days, half_pay_days FROM attendance_period_snapshot_days WHERE finalisation_id = ? AND employee_id = ? AND attendance_date = ?",
                finalisationId, employeeId, date);
        BigDecimal sp = frozen.isEmpty() ? BigDecimal.ZERO : (BigDecimal) frozen.get(0).get("payable_days");
        BigDecimal su = frozen.isEmpty() ? BigDecimal.ZERO : (BigDecimal) frozen.get(0).get("unpaid_days");
        BigDecimal sh = frozen.isEmpty() ? BigDecimal.ZERO : (BigDecimal) frozen.get(0).get("half_pay_days");

        boolean resolved = daily.getUnresolvedReason() == null && daily.getPayableDays() != null;
        boolean same = resolved && daily.getPayableDays().compareTo(sp) == 0 && daily.getUnpaidDays().compareTo(su) == 0 && daily.getHalfPayDays().compareTo(sh) == 0;
        if (same) {
            jdbc.update("UPDATE attendance_correction_requirements SET status = 'NO_LONGER_REQUIRED', resolved_at = now(), updated_at = now() WHERE finalisation_id = ? AND employee_id = ? "
                    + "AND attendance_date = ? AND status IN ('ADJUSTMENT_REQUIRED','PAYROLL_CORRECTION_REQUIRED')", finalisationId, employeeId, date);
            return;
        }
        String status = consumed ? "PAYROLL_CORRECTION_REQUIRED" : "ADJUSTMENT_REQUIRED";
        int rows = jdbc.update("INSERT INTO attendance_correction_requirements(finalisation_id, employee_id, attendance_date, cycle_year, cycle_month, reasons, snapshot_payable, snapshot_unpaid, "
                        + "snapshot_half_pay, current_payable, current_unpaid, current_half_pay, payroll_consumed, status) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) "
                        + "ON CONFLICT (finalisation_id, employee_id, attendance_date) DO UPDATE SET "
                        + "reasons = CASE WHEN position(? in attendance_correction_requirements.reasons) > 0 THEN attendance_correction_requirements.reasons "
                        + "ELSE left(attendance_correction_requirements.reasons || ',' || ?, 300) END, "
                        + "current_payable = EXCLUDED.current_payable, current_unpaid = EXCLUDED.current_unpaid, current_half_pay = EXCLUDED.current_half_pay, "
                        + "payroll_consumed = EXCLUDED.payroll_consumed, status = EXCLUDED.status, resolved_at = NULL, updated_at = now()",
                finalisationId, employeeId, date, period.cycleYear(), period.cycleMonth(), reason, sp, su, sh, daily.getPayableDays(), daily.getUnpaidDays(), daily.getHalfPayDays(), consumed, status,
                reason, reason);
        if (rows > 0) {
            auditService.record("CORRECTION_RAISED", null, employeeId, date, "FINALISATION", String.valueOf(finalisationId), status, reason);
        }
    }

    /**
     * A Leave-owned change (cancellation, conversion) over [from, to]: raise the canonical requirement for every day of every finalised period it touches, even before the daily
     * rows are re-evaluated (Leave publishes the fact; the daily re-evaluation then refines the amounts). Days with no snapshot row are ignored.
     */
    @Transactional
    public int raiseForLeaveChange(Long employeeId, LocalDate from, LocalDate to, String reason) {
        int raised = 0;
        for (PayrollAttendancePeriod period : PayrollAttendancePeriod.overlapping(from, to)) {
            LocalDate[] clip = period.clip(from, to);
            if (clip == null) {
                continue;
            }
            jdbc.query("SELECT pg_advisory_xact_lock_shared(?, ?)", rs -> { }, AttendancePeriodService.LOCK_NAMESPACE, period.cycleYear() * 100 + period.cycleMonth());
            List<Map<String, Object>> active = jdbc.queryForList("SELECT id, payroll_consumed_at FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? AND status = 'FINALISED'",
                    period.cycleYear(), period.cycleMonth());
            if (active.isEmpty()) {
                continue;
            }
            long finalisationId = ((Number) active.get(0).get("id")).longValue();
            boolean consumed = active.get(0).get("payroll_consumed_at") != null;
            String status = consumed ? "PAYROLL_CORRECTION_REQUIRED" : "ADJUSTMENT_REQUIRED";
            raised += jdbc.update("INSERT INTO attendance_correction_requirements(finalisation_id, employee_id, attendance_date, cycle_year, cycle_month, reasons, snapshot_payable, snapshot_unpaid, "
                            + "snapshot_half_pay, payroll_consumed, status) SELECT d.finalisation_id, d.employee_id, d.attendance_date, ?, ?, ?, d.payable_days, d.unpaid_days, d.half_pay_days, ?, ? "
                            + "FROM attendance_period_snapshot_days d WHERE d.finalisation_id = ? AND d.employee_id = ? AND d.attendance_date BETWEEN ? AND ? "
                            + "ON CONFLICT (finalisation_id, employee_id, attendance_date) DO UPDATE SET "
                            + "reasons = CASE WHEN position(? in attendance_correction_requirements.reasons) > 0 THEN attendance_correction_requirements.reasons "
                            + "ELSE left(attendance_correction_requirements.reasons || ',' || ?, 300) END, status = EXCLUDED.status, payroll_consumed = EXCLUDED.payroll_consumed, resolved_at = NULL, updated_at = now()",
                    period.cycleYear(), period.cycleMonth(), reason, consumed, status, finalisationId, employeeId, clip[0], clip[1], reason, reason);
            if (raised > 0) {
                auditService.record("CORRECTION_RAISED", null, employeeId, clip[0], "FINALISATION", String.valueOf(finalisationId), status, reason + " " + clip[0] + ".." + clip[1]);
            }
        }
        return raised;
    }
}
