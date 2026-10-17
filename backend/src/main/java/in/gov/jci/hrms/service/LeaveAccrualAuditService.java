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

/**
 * Append-only audit of the leave accrual engine (onboarding activation, initial credit, run, exception, duplicate suppression, DOJ correction). Own transaction, so the
 * audit of a failed attempt survives its rollback. The actor is the authenticated principal's NAME (never a credential) or the SYSTEM process.
 */
@Service
public class LeaveAccrualAuditService {

    private static final Logger log = LoggerFactory.getLogger(LeaveAccrualAuditService.class);
    public static final String SYSTEM_ACTOR = "leave-accrual-engine";

    private final JdbcTemplate jdbc;

    public LeaveAccrualAuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String eventType, Long subjectEmployeeId, String referenceType, String referenceId, String outcome, String detail) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean principal = auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
        try {
            jdbc.update("INSERT INTO leave_accrual_audit_events(event_type, actor_type, actor_name, subject_employee_id, reference_type, reference_id, outcome_code, detail) VALUES (?,?,?,?,?,?,?,?)",
                    eventType, principal ? "USER" : "SYSTEM", principal ? truncate(auth.getName(), 150) : SYSTEM_ACTOR, subjectEmployeeId, referenceType, referenceId, truncate(outcome, 60), detail);
        } catch (RuntimeException e) {
            log.error("Leave accrual audit event {} could not be written: {}", eventType, e.getMessage());
        }
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
