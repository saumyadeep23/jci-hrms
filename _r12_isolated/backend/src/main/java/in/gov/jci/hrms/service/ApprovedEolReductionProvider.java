package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Policy 4.2.2(ii) / 4.2.3(iv): the half-yearly EL / HPL advance credit is reduced by 1/10th (EL) or 1/18th (HPL) of the Extraordinary Leave taken in the
 * previous half-year. This provider supplies those EOL days from sanctioned Extraordinary Leave applications (only the part inside the half-year counts).
 * Dies-non days have no authoritative event source yet and are not invented.
 */
@Component
@Primary
public class ApprovedEolReductionProvider implements QualifyingLeaveReductionProvider {
    private final JdbcTemplate jdbc;

    public ApprovedEolReductionProvider(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public BigDecimal qualifyingDays(Employee employee, LocalDate from, LocalDate to) {
        BigDecimal days = jdbc.queryForObject(
                "SELECT COALESCE(SUM((LEAST(a.end_date, ?::date) - GREATEST(a.start_date, ?::date)) + 1), 0) "
                + "FROM leave_applications a JOIN leave_types t ON t.id = a.leave_type_id "
                + "WHERE a.employee_id = ? AND t.code = 'EOL' AND a.deleted_at IS NULL AND a.status = 'APPROVED' AND a.start_date <= ?::date AND a.end_date >= ?::date",
                BigDecimal.class, java.sql.Date.valueOf(to), java.sql.Date.valueOf(from), employee.getId(), java.sql.Date.valueOf(to), java.sql.Date.valueOf(from));
        return days == null ? BigDecimal.ZERO : days;
    }

    /**
     * Dies-non = unauthorised absence (and LWP-falling late penalties) taken from the FINALISED payroll attendance snapshot: the unpaid part of ABSENT / HALF_DAY_ABSENT / MISSED_PUNCH /
     * LATE_SHORT_HOURS / UNAUTHORIZED_LATE days. Sanctioned Leave Without Pay is not dies-non. A period that is not finalised contributes nothing (no guess). Suspension treated as dies-non
     * has no authoritative marker in the data model yet (see docs/leave/LEAVE_ACCRUAL_ENGINE.md).
     */
    @Override
    public BigDecimal diesNonDays(Employee employee, LocalDate from, LocalDate to) {
        BigDecimal days = jdbc.queryForObject(
                "SELECT COALESCE(SUM(d.unpaid_days), 0) FROM attendance_period_snapshot_days d JOIN attendance_period_finalisations f ON f.id = d.finalisation_id AND f.status = 'FINALISED' "
                + "WHERE d.employee_id = ? AND d.attendance_date BETWEEN ? AND ? AND d.detail_status IN ('ABSENT','HALF_DAY_ABSENT','MISSED_PUNCH','LATE_SHORT_HOURS','UNAUTHORIZED_LATE')",
                BigDecimal.class, employee.getId(), java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        return days == null ? BigDecimal.ZERO : days;
    }

    /** Sanctioned leave whose rule (the version snapshotted on the application) sets extra_params.noElHplAccrual - Sabbatical Leave: the absence earns neither EL nor HPL. */
    @Override
    public BigDecimal sabbaticalDays(Employee employee, LocalDate from, LocalDate to) {
        BigDecimal days = jdbc.queryForObject(
                "SELECT COALESCE(SUM((LEAST(a.end_date, ?::date) - GREATEST(a.start_date, ?::date)) + 1), 0) "
                + "FROM leave_applications a JOIN leave_category_rules r ON r.id = a.policy_rule_id "
                + "WHERE a.employee_id = ? AND a.deleted_at IS NULL AND a.status = 'APPROVED' AND r.extra_params ->> 'noElHplAccrual' = 'true' AND a.start_date <= ?::date AND a.end_date >= ?::date",
                BigDecimal.class, java.sql.Date.valueOf(to), java.sql.Date.valueOf(from), employee.getId(), java.sql.Date.valueOf(to), java.sql.Date.valueOf(from));
        return days == null ? BigDecimal.ZERO : days;
    }
}
