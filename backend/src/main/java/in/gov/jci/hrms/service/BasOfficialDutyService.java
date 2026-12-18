package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.ZoneId;

/** HR attendance evidence lives in the audited BAS resolution ledger, independently of tours. */
@Service
public class BasOfficialDutyService {
    private final JdbcTemplate jdbc;
    private final AttendanceDayLock dayLock;
    public BasOfficialDutyService(JdbcTemplate jdbc, AttendanceDayLock dayLock) {
        this.jdbc = jdbc; this.dayLock = dayLock;
    }

    public String validateAndDescribe(Long employeeId, LocalDate date, Long actorId, String remarks, String reference) {
        if (actorId == null) throw new BusinessRuleViolationException("An identified HR officer is required to record official duty");
        if (remarks == null || remarks.isBlank()) throw new BusinessRuleViolationException("Remarks are required to record official duty");
        String orderReference = reference == null ? "" : reference.trim();
        if (orderReference.length() > 200 || remarks.trim().length() > 250)
            throw new BusinessRuleViolationException("Approval reference must be within 200 characters and remarks within 250 characters");
        if (date.isAfter(LocalDate.now(ZoneId.of("Asia/Kolkata")))) throw new BusinessRuleViolationException("Cannot regularise official duty for a future date");
        dayLock.lock(employeeId, date);
        var period = PayrollAttendancePeriod.containing(date);
        jdbc.query("SELECT pg_advisory_xact_lock_shared(?, ?)", rs -> { },
                AttendancePeriodService.LOCK_NAMESPACE, period.cycleYear() * 100 + period.cycleMonth());
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM attendance_period_finalisations WHERE cycle_year = ? AND cycle_month = ? AND status = 'FINALISED')",
                Boolean.class, period.cycleYear(), period.cycleMonth())))
            throw new BusinessRuleViolationException("Official duty cannot change a finalised attendance period. Reopen the period first.");
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM daily_attendance WHERE employee_id = ? AND attendance_date = ? AND finalised_version IS NOT NULL)",
                Boolean.class, employeeId, java.sql.Date.valueOf(date))))
            throw new BusinessRuleViolationException("Official duty cannot change finalised attendance. Reopen the period first.");
        return "Approval/order reference: " + (orderReference.isEmpty() ? "Not provided" : orderReference) + "\nHR remarks: " + remarks.trim();
    }

    public boolean covers(Long employeeId, LocalDate date) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM bas_import_rows WHERE employee_id = ? AND attendance_date = ? AND status = 'RESOLVED' AND resolution_type = 'OFFICIAL_DUTY' AND resolution_reference_id IS NULL AND resolution_remarks LIKE 'Approval/order reference: %' AND resolved_by_employee_id IS NOT NULL)",
                Boolean.class, employeeId, java.sql.Date.valueOf(date)));
    }
}
