package in.gov.jci.hrms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Append-only domain audit of the Attendance Engine (punch accepted / rejected / duplicate ignored, offline sync, regularization, daily recompute, period
 * finalised / reopened / re-finalised, correction raised). Written in its OWN transaction so the audit of a refused action survives the rollback of the action itself.
 *
 * Actor: the authenticated principal when there is one; otherwise the SYSTEM process - a system aggregation never impersonates an employee.
 * No biometric material (template, probe) is ever passed to, or stored by, this class.
 */
@Service
public class AttendanceAuditService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceAuditService.class);
    public static final String SYSTEM_ACTOR = "attendance-engine";

    private final JdbcTemplate jdbc;

    public AttendanceAuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** {@code actorEmployeeId} is the employee behind the authenticated principal, or null (then the actor is the system process unless a principal exists). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String eventType, Long actorEmployeeId, Long subjectEmployeeId, LocalDate attendanceDate, String referenceType, String referenceId,
                       String outcomeCode, String detail) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean principal = auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
        String actorType = !principal ? "SYSTEM" : actorEmployeeId != null ? "EMPLOYEE" : "USER";
        String actorName = principal ? String.valueOf(auth.getName()) : SYSTEM_ACTOR;
        try {
            jdbc.update("INSERT INTO attendance_audit_events(event_type, actor_type, actor_employee_id, actor_name, subject_employee_id, attendance_date, "
                            + "reference_type, reference_id, outcome_code, detail) VALUES (?,?,?,?,?,?,?,?,?,?)",
                    eventType, actorType, principal ? actorEmployeeId : null, truncate(actorName, 150), subjectEmployeeId, attendanceDate, referenceType, referenceId,
                    truncate(outcomeCode, 60), detail);
        } catch (RuntimeException e) {
            // An audit failure must never turn a punch into a 500; it is logged for operations and the business action proceeds on its own transaction.
            log.error("Attendance audit event {} could not be written: {}", eventType, e.getMessage());
        }
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
