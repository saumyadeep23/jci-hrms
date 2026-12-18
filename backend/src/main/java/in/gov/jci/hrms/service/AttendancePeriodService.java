package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.AttendancePeriodBlockedException;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Payroll-period FINALISATION of attendance: the bridge between the daily results Attendance owns and the figures Payroll consumes.
 *
 *  assess    - re-derives every in-window employee-day through the ONE daily pipeline, then reads back the authoritative daily results and reports every UNRESOLVED item
 *              (pending regularization, leave/tour conflict, unconfirmed leave pay treatment, an unevaluated day, an unknown separation date). An incomplete/no-punch day
 *              with nothing pending resolves on its own to ABSENT (an unpaid day, not an open exception) - only a PENDING regularization keeps such a day unresolved. No day is guessed.
 *  finalise  - refuses while anything is unresolved (AttendancePeriodBlockedException lists the exceptions). Otherwise, under a period lock, publishes an IMMUTABLE snapshot
 *              (attendance_period_snapshot_days, one row per employee per period day) with a version, freezes attendance_payroll_cutoff, and audits it. No money is calculated.
 *  reopen    - maker-checker: an authorised HR user REQUESTS with a mandatory reason; a DIFFERENT authorised user approves. Only a period Payroll has NOT consumed can be reopened;
 *              the old snapshot is retained (SUPERSEDED), the cutoff unfrozen, and re-finalisation links a new version to it. Once consumed, only the canonical correction
 *              requirement applies (see AttendanceCorrectionService) - the snapshot is never rewritten.
 * The period is the payroll attendance period (26th previous month .. 25th), always via PayrollAttendancePeriod.
 */
@Service
public class AttendancePeriodService {

    public interface ProgressListener { void update(int completedDays, int totalDays); }

    /** advisory-lock namespace for one payroll period (shared with AttendanceCorrectionService and the payroll consumption mark). */
    public static final int LOCK_NAMESPACE = 120;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    public record PeriodException(String employeeCode, LocalDate date, String code, String detail) {
    }

    public record Assessment(PayrollAttendancePeriod period, int employees, int days, List<PeriodException> exceptions, boolean ready) {
    }

    public record Status(PayrollAttendancePeriod period, boolean finalised, Integer version, Long finalisationId, java.time.Instant finalisedAt, boolean payrollConsumed,
                         int openCorrections, boolean reopenPending, int supersededVersions, Long pendingReopenRequestId) {
    }

    public record EmployeeTotals(String employeeCode, BigDecimal payableDays, BigDecimal unpaidDays, BigDecimal halfPayDays, BigDecimal paidAbsenceDays, int days) {
    }

    private record Day(long employeeId, String employeeCode, LocalDate date, String dayClass, String detailStatus, BigDecimal payable, BigDecimal unpaid, BigDecimal half,
                       BigDecimal paidAbsence, Long dailyId, Integer revision, Long leaveApplicationId) {
    }

    private record Window(long employeeId, String code, LocalDate from, LocalDate to, boolean separationUnknown) {
    }

    private final JdbcTemplate jdbc;
    private final AttendanceAggregationService aggregationService;
    private final AttendanceAuditService auditService;
    private final TransactionTemplate tx;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public AttendancePeriodService(JdbcTemplate jdbc, AttendanceAggregationService aggregationService, AttendanceAuditService auditService, PlatformTransactionManager txManager) {
        this(jdbc, aggregationService, auditService, txManager, Clock.system(IST));
    }

    AttendancePeriodService(JdbcTemplate jdbc, AttendanceAggregationService aggregationService, AttendanceAuditService auditService, PlatformTransactionManager txManager, Clock clock) {
        this.jdbc = jdbc;
        this.aggregationService = aggregationService;
        this.auditService = auditService;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // assessment
    // ------------------------------------------------------------------------------------------------------------------------------------------

    /** Maker action: re-evaluates the period's days and reports the exceptions. Writes only the daily results (their own re-runnable projection); never a snapshot. */
    public Assessment prepare(int cycleYear, int cycleMonth, Long actorEmployeeId) {
        return prepare(cycleYear, cycleMonth, actorEmployeeId, null);
    }

    public Assessment prepare(int cycleYear, int cycleMonth, Long actorEmployeeId, ProgressListener progressListener) {
        PayrollAttendancePeriod period = period(cycleYear, cycleMonth);
        Assessment a = assess(period, true, progressListener).assessment;
        auditService.record("PERIOD_ASSESSED", actorEmployeeId, null, null, "PERIOD", period.label(), a.ready() ? "READY" : "EXCEPTIONS=" + a.exceptions().size(),
                a.employees() + " employee(s), " + a.days() + " day(s)");
        return a;
    }

    /**
     * Resolution-desk action. This does not write an attendance decision itself: it only asks the
     * normal daily-attendance pipeline to derive the one employee-date again from its source
     * records (calendar, leave, duty, regularisation and punches).
     */
    public Assessment reEvaluateException(int cycleYear, int cycleMonth, String employeeCode, LocalDate attendanceDate, Long actorEmployeeId) {
        PayrollAttendancePeriod period = period(cycleYear, cycleMonth);
        if (attendanceDate.isBefore(period.start()) || attendanceDate.isAfter(period.end())) {
            throw new BusinessRuleViolationException("PERIOD_EXCEPTION_DATE_OUTSIDE_CYCLE: the selected date is outside " + period.label());
        }
        Long employeeId = jdbc.query("SELECT id FROM employees WHERE employee_code = ? AND deleted_at IS NULL", rs -> rs.next() ? rs.getLong(1) : null, employeeCode);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("PERIOD_EXCEPTION_EMPLOYEE_NOT_FOUND: employee " + employeeCode + " is not available");
        }
        try {
            aggregationService.evaluateDay(employeeId, attendanceDate, "PERIOD_EXCEPTION_RESOLUTION");
        } catch (RuntimeException e) {
            throw new BusinessRuleViolationException("PERIOD_EXCEPTION_REEVALUATE_FAILED: " + employeeCode + " on " + attendanceDate + " could not be evaluated: " + safeMessage(e));
        }
        Assessment assessment = assess(period, false).assessment;
        auditService.record("PERIOD_EXCEPTION_REEVALUATED", actorEmployeeId, employeeId, null, "PERIOD", period.label(),
                employeeCode + " / " + attendanceDate, assessment.ready() ? "READY" : "EXCEPTIONS=" + assessment.exceptions().size());
        return assessment;
    }

    private static String safeMessage(RuntimeException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "the daily attendance rules rejected the source data" : message;
    }

    private static final class Assessed {
        final Assessment assessment;
        final List<Day> days;

        Assessed(Assessment assessment, List<Day> days) {
            this.assessment = assessment;
            this.days = days;
        }
    }

    private Assessed assess(PayrollAttendancePeriod period, boolean refresh) {
        return assess(period, refresh, null);
    }

    private Assessed assess(PayrollAttendancePeriod period, boolean refresh, ProgressListener progressListener) {
        LocalDate today = LocalDate.now(clock);
        if (!period.end().isBefore(today)) {
            throw new BusinessRuleViolationException("PERIOD_NOT_CLOSED: the payroll attendance period " + period.label() + " has not ended yet");
        }
        List<Window> windows = employmentWindows(period);
        List<PeriodException> exceptions = new ArrayList<>();

        if (refresh) {
            int total = windows.stream().mapToInt(w -> (int) (java.time.temporal.ChronoUnit.DAYS.between(w.from(), w.to()) + 1)).sum();
            int completed = 0;
            if (progressListener != null) progressListener.update(0, total);
            for (Window w : windows) {
                for (LocalDate d = w.from(); !d.isAfter(w.to()); d = d.plusDays(1)) {
                    try {
                        aggregationService.evaluateDay(w.employeeId(), d, "PERIOD_PREPARATION");
                    } catch (RuntimeException e) {
                        exceptions.add(new PeriodException(w.code(), d, "DAY_NOT_EVALUATED", e.getMessage()));
                    }
                    completed++;
                    if (progressListener != null) progressListener.update(completed, total);
                }
            }
        }

        Map<String, Map<String, Object>> daily = new HashMap<>();
        jdbc.query("SELECT employee_id, attendance_date, id, detail_status, payable_days, unpaid_days, half_pay_days, paid_absence_days, unresolved_reason, result_revision, leave_application_id "
                        + "FROM daily_attendance WHERE attendance_date BETWEEN ? AND ?",
                rs -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("detail", rs.getString("detail_status"));
                    row.put("p", rs.getBigDecimal("payable_days"));
                    row.put("u", rs.getBigDecimal("unpaid_days"));
                    row.put("h", rs.getBigDecimal("half_pay_days"));
                    row.put("a", rs.getBigDecimal("paid_absence_days"));
                    row.put("reason", rs.getString("unresolved_reason"));
                    row.put("rev", rs.getInt("result_revision"));
                    long leave = rs.getLong("leave_application_id");
                    row.put("leave", rs.wasNull() ? null : leave);
                    daily.put(rs.getLong("employee_id") + "|" + rs.getDate("attendance_date").toLocalDate(), row);
                }, Date.valueOf(period.start()), Date.valueOf(period.end()));

        List<Day> days = new ArrayList<>();
        for (Window w : windows) {
            if (w.separationUnknown()) {
                exceptions.add(new PeriodException(w.code(), period.start(), "SEPARATION_DATE_UNKNOWN",
                        "the employee is recorded as separated but no release order fixes the last day of service"));
            }
            for (LocalDate d = period.start(); !d.isAfter(period.end()); d = d.plusDays(1)) {
                boolean employed = !d.isBefore(w.from()) && !d.isAfter(w.to());
                if (!employed) {
                    days.add(new Day(w.employeeId(), w.code(), d, "NOT_EMPLOYED", null, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                            BigDecimal.ZERO.setScale(2), null, null, null));
                    continue;
                }
                Map<String, Object> row = daily.get(w.employeeId() + "|" + d);
                if (row == null) {
                    exceptions.add(new PeriodException(w.code(), d, "DAY_NOT_EVALUATED", "no daily attendance result exists for this day"));
                    continue;
                }
                String reason = (String) row.get("reason");
                if (reason != null || row.get("p") == null) {
                    exceptions.add(new PeriodException(w.code(), d, reason != null ? reason : "DAY_UNRESOLVED", "detail status " + row.get("detail")));
                    continue;
                }
                days.add(new Day(w.employeeId(), w.code(), d, String.valueOf(row.get("detail")), String.valueOf(row.get("detail")), (BigDecimal) row.get("p"),
                        (BigDecimal) row.get("u"), (BigDecimal) row.get("h"), (BigDecimal) row.get("a"), (Long) row.get("id"), (Integer) row.get("rev"), (Long) row.get("leave")));
            }
        }
        // BAS blank-punch rows are explicit evidence that the physical-device extract did not classify the day.
        // They are never inferred as absence; the BAS workbench must resolve them before a payroll snapshot can be made.
        jdbc.query("SELECT e.employee_code, r.attendance_date FROM bas_import_rows r JOIN employees e ON e.id = r.employee_id "
                        + "WHERE r.status = 'PENDING_CLASSIFICATION' AND r.attendance_date BETWEEN ? AND ? ORDER BY e.employee_code, r.attendance_date",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> exceptions.add(new PeriodException(rs.getString(1), rs.getDate(2).toLocalDate(), "BAS_PENDING_CLASSIFICATION",
                        "BAS supplied this employee-date without an IN/OUT punch; classify it in BAS Log Import")),
                Date.valueOf(period.start()), Date.valueOf(period.end()));
        // one exception row per (employee, date, code): the refresh loop and the read-back can both report the same day
        Map<String, PeriodException> unique = new LinkedHashMap<>();
        for (PeriodException e : exceptions) {
            unique.putIfAbsent(e.employeeCode() + "|" + e.date() + "|" + e.code(), e);
        }
        List<PeriodException> ordered = new ArrayList<>(unique.values());
        Assessment assessment = new Assessment(period, windows.size(), days.size(), ordered, ordered.isEmpty());
        return new Assessed(assessment, days);
    }

    /**
     * Who is in scope and for which dates. An employee is in scope when their employment overlaps the period; the window runs from the joining date to the last day of service
     * (target release date of an issued release order). Days outside the window are recorded as NOT_EMPLOYED - never as an absence. A separated employee with NO release order is in
     * scope only if there is attendance evidence in the period, and is then reported (SEPARATION_DATE_UNKNOWN) instead of guessed.
     */
    private List<Window> employmentWindows(PayrollAttendancePeriod period) {
        List<Window> windows = new ArrayList<>();
        jdbc.query("SELECT e.id, e.employee_code, e.date_of_joining, e.status, "
                        + "(SELECT x.target_release_date FROM exit_clearance_requests x WHERE x.employee_id = e.id AND x.status = 'RELEASE_ORDER_ISSUED' ORDER BY x.id DESC LIMIT 1) AS last_day, "
                        + "(EXISTS (SELECT 1 FROM daily_attendance d WHERE d.employee_id = e.id AND d.attendance_date BETWEEN ? AND ?) "
                        + " OR EXISTS (SELECT 1 FROM mobile_punches p WHERE p.employee_id = e.id AND p.attendance_date BETWEEN ? AND ?)) AS has_evidence "
                        + "FROM employees e WHERE e.deleted_at IS NULL AND NOT e.external_officer AND e.date_of_joining <= ? ORDER BY e.employee_code",
                rs -> {
                    LocalDate joining = rs.getDate("date_of_joining").toLocalDate();
                    Date lastDayRaw = rs.getDate("last_day");
                    LocalDate lastDay = lastDayRaw == null ? null : lastDayRaw.toLocalDate();
                    String status = rs.getString("status");
                    boolean separatedStatus = List.of("RETIRED", "RESIGNED", "TERMINATED", "DECEASED").contains(status);
                    boolean unknown = separatedStatus && lastDay == null;
                    if (unknown && !rs.getBoolean("has_evidence")) {
                        return;
                    }
                    LocalDate from = joining.isAfter(period.start()) ? joining : period.start();
                    LocalDate to = lastDay != null && lastDay.isBefore(period.end()) ? lastDay : period.end();
                    if (to.isBefore(from)) {
                        return;
                    }
                    windows.add(new Window(rs.getLong("id"), rs.getString("employee_code"), from, to, unknown));
                }, Date.valueOf(period.start()), Date.valueOf(period.end()), Date.valueOf(period.start()), Date.valueOf(period.end()), Date.valueOf(period.end()));
        return windows;
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // finalise
    // ------------------------------------------------------------------------------------------------------------------------------------------

    public Status finalise(int cycleYear, int cycleMonth, Long actorEmployeeId, String actorName) {
        return finalise(cycleYear, cycleMonth, actorEmployeeId, actorName, null, null);
    }

    public Status finalise(int cycleYear, int cycleMonth, Long actorEmployeeId, String actorName,
                           ProgressListener progressListener, java.util.function.Consumer<String> stageListener) {
        PayrollAttendancePeriod period = period(cycleYear, cycleMonth);
        if (activeFinalisationId(period) != null) {
            throw new BusinessRuleViolationException("ATTENDANCE_PERIOD_ALREADY_FINALISED: " + period.label() + " already has a finalised snapshot; reopen it (maker-checker) to re-finalise");
        }
        // 1. re-derive every day (their own transactions), before the period lock is taken
        if (stageListener != null) stageListener.accept("Rechecking attendance days");
        Assessment first = assess(period, true, progressListener).assessment;
        if (!first.ready()) {
            blocked(period, first, actorEmployeeId);
        }
        // 2. under the period lock: re-read (no re-derivation), and publish
        if (stageListener != null) stageListener.accept("Waiting for the period lock");
        tx.executeWithoutResult(status -> {
            jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", rs -> { }, LOCK_NAMESPACE, period.cycleYear() * 100 + period.cycleMonth());
            if (stageListener != null) stageListener.accept("Validating the final attendance results");
            if (activeFinalisationId(period) != null) {
                throw new BusinessRuleViolationException("ATTENDANCE_PERIOD_ALREADY_FINALISED: " + period.label() + " was finalised concurrently");
            }
            Assessed locked = assess(period, false);
            if (!locked.assessment.ready()) {
                blocked(period, locked.assessment, actorEmployeeId);
            }
            if (stageListener != null) stageListener.accept("Saving the attendance snapshot");
            Integer version = jdbc.queryForObject("SELECT COALESCE(MAX(version), 0) + 1 FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ?", Integer.class,
                    period.cycleYear(), period.cycleMonth());
            List<Long> previous = jdbc.queryForList("SELECT id FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? ORDER BY version DESC LIMIT 1", Long.class,
                    period.cycleYear(), period.cycleMonth());
            Long id = jdbc.queryForObject("INSERT INTO attendance_period_finalisations(cycle_year, cycle_month, period_start, period_end, version, status, employee_count, "
                            + "finalised_by_employee_id, finalised_by_name, supersedes_id) VALUES (?,?,?,?,?,'FINALISED',?,?,?,?) RETURNING id",
                    Long.class, period.cycleYear(), period.cycleMonth(), Date.valueOf(period.start()), Date.valueOf(period.end()), version, locked.assessment.employees(),
                    actorEmployeeId, actorName == null ? AttendanceAuditService.SYSTEM_ACTOR : actorName, previous.isEmpty() ? null : previous.get(0));
            jdbc.batchUpdate("INSERT INTO attendance_period_snapshot_days(finalisation_id, employee_id, attendance_date, day_class, detail_status, payable_days, unpaid_days, half_pay_days, "
                            + "paid_absence_days, daily_attendance_id, daily_revision, leave_application_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                    locked.days, 500, (ps, d) -> {
                        ps.setLong(1, id);
                        ps.setLong(2, d.employeeId());
                        ps.setDate(3, Date.valueOf(d.date()));
                        ps.setString(4, d.dayClass());
                        ps.setString(5, d.detailStatus());
                        ps.setBigDecimal(6, d.payable());
                        ps.setBigDecimal(7, d.unpaid());
                        ps.setBigDecimal(8, d.half());
                        ps.setBigDecimal(9, d.paidAbsence());
                        ps.setObject(10, d.dailyId());
                        ps.setObject(11, d.revision());
                        ps.setObject(12, d.leaveApplicationId());
                    });
            jdbc.update("UPDATE daily_attendance SET finalised_version = ? WHERE attendance_date BETWEEN ? AND ? AND unresolved_reason IS NULL", version,
                    Date.valueOf(period.start()), Date.valueOf(period.end()));
            // the earlier version's open requirements are settled by this re-finalisation (only an UNCONSUMED period can have been reopened)
            jdbc.update("UPDATE attendance_correction_requirements SET status = 'RESOLVED_BY_REFINALISATION', resolved_at = now(), updated_at = now() "
                    + "WHERE cycle_year = ? AND cycle_month = ? AND finalisation_id <> ? AND status IN ('ADJUSTMENT_REQUIRED','PAYROLL_CORRECTION_REQUIRED')", period.cycleYear(), period.cycleMonth(), id);
            jdbc.update("INSERT INTO attendance_payroll_cutoff(cutoff_month, cutoff_year, period_start, period_end, is_frozen, frozen_at, frozen_by) VALUES (?,?,?,?,true,now(),?) "
                            + "ON CONFLICT (cutoff_month, cutoff_year) DO UPDATE SET is_frozen = true, frozen_at = now(), frozen_by = EXCLUDED.frozen_by, period_start = EXCLUDED.period_start, "
                            + "period_end = EXCLUDED.period_end",
                    period.cycleMonth(), period.cycleYear(), Date.valueOf(period.start()), Date.valueOf(period.end()), actorEmployeeId);
            auditService.record(version == 1 ? "PERIOD_FINALISED" : "PERIOD_REFINALISED", actorEmployeeId, null, null, "PERIOD", period.label(), "V" + version,
                    locked.assessment.employees() + " employee(s), " + locked.assessment.days() + " day(s)");
            if (stageListener != null) stageListener.accept("Committing the attendance snapshot");
        });
        return status(cycleYear, cycleMonth);
    }

    private void blocked(PayrollAttendancePeriod period, Assessment a, Long actorEmployeeId) {
        auditService.record("PERIOD_FINALISATION_BLOCKED", actorEmployeeId, null, null, "PERIOD", period.label(), "EXCEPTIONS=" + a.exceptions().size(), null);
        List<String> sample = a.exceptions().stream().limit(10).map(e -> e.employeeCode() + " " + e.date() + " " + e.code()).toList();
        throw new AttendancePeriodBlockedException(a.exceptions().size(), sample);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // reopen (maker-checker)
    // ------------------------------------------------------------------------------------------------------------------------------------------

    public long requestReopen(int cycleYear, int cycleMonth, Long requesterEmployeeId, String reason) {
        if (requesterEmployeeId == null) {
            throw new AccessDeniedException("A reopen request must be made by an identified HR user");
        }
        if (reason == null || reason.trim().length() < 10) {
            throw new BusinessRuleViolationException("REOPEN_REASON_REQUIRED: a reason of at least 10 characters is mandatory");
        }
        PayrollAttendancePeriod period = period(cycleYear, cycleMonth);
        Long requestId = tx.execute(status -> {
            Map<String, Object> active = activeFinalisation(period);
            if (active == null) {
                throw new BusinessRuleViolationException("ATTENDANCE_PERIOD_NOT_FINALISED: " + period.label() + " has no finalised snapshot to reopen");
            }
            if (active.get("payroll_consumed_at") != null) {
                throw new BusinessRuleViolationException("PAYROLL_ALREADY_CONSUMED: " + period.label() + " was consumed by Payroll and cannot be reopened; use the correction requirements");
            }
            Integer pending = jdbc.queryForObject("SELECT COUNT(*) FROM attendance_period_reopen_requests WHERE finalisation_id = ? AND status = 'PENDING'", Integer.class, active.get("id"));
            if (pending != null && pending > 0) {
                throw new BusinessRuleViolationException("REOPEN_ALREADY_REQUESTED: a reopen request for " + period.label() + " is already pending");
            }
            return jdbc.queryForObject("INSERT INTO attendance_period_reopen_requests(finalisation_id, requested_by_employee_id, reason) VALUES (?,?,?) RETURNING id", Long.class,
                    active.get("id"), requesterEmployeeId, reason.trim());
        });
        auditService.record("PERIOD_REOPEN_REQUESTED", requesterEmployeeId, null, null, "PERIOD", period.label(), "PENDING", reason.trim());
        return requestId;
    }

    public Status decideReopen(long requestId, boolean approve, Long deciderEmployeeId, String remarks) {
        if (deciderEmployeeId == null) {
            throw new AccessDeniedException("A reopen decision must be made by an identified HR user");
        }
        Map<String, Object> request;
        try {
            request = jdbc.queryForMap("SELECT r.id, r.status, r.requested_by_employee_id, f.cycle_year, f.cycle_month, f.id AS finalisation_id FROM attendance_period_reopen_requests r "
                    + "JOIN attendance_period_finalisations f ON f.id = r.finalisation_id WHERE r.id = ?", requestId);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw new BusinessRuleViolationException("No such reopen request: " + requestId);
        }
        int year = ((Number) request.get("cycle_year")).intValue();
        int month = ((Number) request.get("cycle_month")).intValue();
        if (((Number) request.get("requested_by_employee_id")).longValue() == deciderEmployeeId) {
            throw new AccessDeniedException("MAKER_CHECKER_VIOLATION: the requester of a reopen cannot decide it");
        }
        PayrollAttendancePeriod period = period(year, month);
        tx.executeWithoutResult(status -> {
            jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", rs -> { }, LOCK_NAMESPACE, year * 100 + month);
            String current = jdbc.queryForObject("SELECT status FROM attendance_period_reopen_requests WHERE id = ?", String.class, requestId);
            if (!"PENDING".equals(current)) {
                throw new BusinessRuleViolationException("REOPEN_ALREADY_DECIDED: request " + requestId + " is already " + current);
            }
            if (approve) {
                Map<String, Object> active = activeFinalisation(period);
                if (active == null || ((Number) active.get("id")).longValue() != ((Number) request.get("finalisation_id")).longValue()) {
                    throw new BusinessRuleViolationException("ATTENDANCE_PERIOD_NOT_FINALISED: the snapshot this request refers to is no longer the active one");
                }
                if (active.get("payroll_consumed_at") != null) {
                    throw new BusinessRuleViolationException("PAYROLL_ALREADY_CONSUMED: " + period.label() + " was consumed by Payroll and cannot be reopened");
                }
                jdbc.update("UPDATE attendance_period_finalisations SET status = 'SUPERSEDED' WHERE id = ?", active.get("id"));
                jdbc.update("UPDATE attendance_payroll_cutoff SET is_frozen = false WHERE cutoff_month = ? AND cutoff_year = ?", month, year);
            }
            jdbc.update("UPDATE attendance_period_reopen_requests SET status = ?, decided_by_employee_id = ?, decided_at = now(), decision_remarks = ? WHERE id = ?",
                    approve ? "APPROVED" : "REJECTED", deciderEmployeeId, remarks, requestId);
        });
        auditService.record(approve ? "PERIOD_REOPENED" : "PERIOD_REOPEN_REJECTED", deciderEmployeeId, null, null, "PERIOD", period.label(), approve ? "REOPENED" : "REJECTED", remarks);
        return status(year, month);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // read side
    // ------------------------------------------------------------------------------------------------------------------------------------------

    public Status status(int cycleYear, int cycleMonth) {
        PayrollAttendancePeriod period = period(cycleYear, cycleMonth);
        Map<String, Object> active = activeFinalisation(period);
        Integer superseded = jdbc.queryForObject("SELECT COUNT(*) FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? AND status = 'SUPERSEDED'", Integer.class,
                cycleYear, cycleMonth);
        if (active == null) {
            return new Status(period, false, null, null, null, false, 0, false, superseded == null ? 0 : superseded, null);
        }
        Integer open = jdbc.queryForObject("SELECT COUNT(*) FROM attendance_correction_requirements WHERE finalisation_id = ? AND status IN ('ADJUSTMENT_REQUIRED','PAYROLL_CORRECTION_REQUIRED')",
                Integer.class, active.get("id"));
        List<Long> pending = jdbc.queryForList("SELECT id FROM attendance_period_reopen_requests WHERE finalisation_id = ? AND status = 'PENDING'", Long.class, active.get("id"));
        return new Status(period, true, ((Number) active.get("version")).intValue(), ((Number) active.get("id")).longValue(),
                ((java.sql.Timestamp) active.get("finalised_at")).toInstant(), active.get("payroll_consumed_at") != null, open == null ? 0 : open, !pending.isEmpty(),
                superseded == null ? 0 : superseded, pending.isEmpty() ? null : pending.get(0));
    }

    /** Per-employee totals of the ACTIVE snapshot (employee code only - no internal id in the payload). */
    public List<EmployeeTotals> totals(int cycleYear, int cycleMonth) {
        Map<String, Object> active = activeFinalisation(period(cycleYear, cycleMonth));
        if (active == null) {
            throw new in.gov.jci.hrms.exception.AttendancePeriodNotFinalisedException(period(cycleYear, cycleMonth).label() + " has no finalised snapshot");
        }
        return jdbc.query("SELECT e.employee_code, SUM(d.payable_days) p, SUM(d.unpaid_days) u, SUM(d.half_pay_days) h, SUM(d.paid_absence_days) a, COUNT(*) n "
                        + "FROM attendance_period_snapshot_days d JOIN employees e ON e.id = d.employee_id WHERE d.finalisation_id = ? GROUP BY e.employee_code ORDER BY e.employee_code",
                (rs, i) -> new EmployeeTotals(rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getInt(6)), active.get("id"));
    }

    public List<Map<String, Object>> corrections(int cycleYear, int cycleMonth) {
        return jdbc.queryForList("SELECT e.employee_code, c.attendance_date, c.reasons, c.status, c.snapshot_payable, c.snapshot_unpaid, c.snapshot_half_pay, c.current_payable, c.current_unpaid, "
                + "c.current_half_pay, c.payroll_consumed FROM attendance_correction_requirements c JOIN employees e ON e.id = c.employee_id WHERE c.cycle_year = ? AND c.cycle_month = ? "
                + "ORDER BY e.employee_code, c.attendance_date", cycleYear, cycleMonth);
    }

    private Long activeFinalisationId(PayrollAttendancePeriod period) {
        Map<String, Object> a = activeFinalisation(period);
        return a == null ? null : ((Number) a.get("id")).longValue();
    }

    private Map<String, Object> activeFinalisation(PayrollAttendancePeriod period) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, version, finalised_at, payroll_consumed_at FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? AND status = 'FINALISED'",
                period.cycleYear(), period.cycleMonth());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static PayrollAttendancePeriod period(int cycleYear, int cycleMonth) {
        try {
            return PayrollAttendancePeriod.of(cycleYear, cycleMonth);
        } catch (RuntimeException e) {
            throw new BusinessRuleViolationException("Invalid payroll period " + cycleYear + "-" + cycleMonth);
        }
    }
}
