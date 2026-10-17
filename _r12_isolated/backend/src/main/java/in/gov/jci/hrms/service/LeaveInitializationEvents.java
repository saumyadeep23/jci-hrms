package in.gov.jci.hrms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDate;

/**
 * The smallest reliable integration between PIMS onboarding and ALMS. PIMS publishes {@link EmployeeCodeGenerated} from the transaction that persists the employee (and so the Employee
 * Code); it knows nothing about Leave. This listener
 *  - BEFORE_COMMIT writes the initialization request into the SAME transaction (outbox: employee exists <=> request exists; a rollback of onboarding leaves no orphan request and no credit);
 *  - AFTER_COMMIT attempts the initialization at once, in its own transactions. If that fails or the process dies, the request is still there and is retried - it is never lost.
 * A Date-of-Joining change is forwarded to {@link LeaveCreditCorrectionService} in the same transaction.
 */
@Component
public class LeaveInitializationEvents {

    /** Published once the Employee Code of a NEW employee is persisted (not for imports that write employees directly - migrated employees are deliberately not initialized). */
    public record EmployeeCodeGenerated(Long employeeId, String employeeCode) {
    }

    public record DateOfJoiningChanged(Long employeeId, LocalDate previous, LocalDate corrected) {
    }

    private static final Logger log = LoggerFactory.getLogger(LeaveInitializationEvents.class);

    private final JdbcTemplate jdbc;
    private final LeaveInitialCreditService initialCredit;
    private final LeaveCreditCorrectionService correction;

    public LeaveInitializationEvents(JdbcTemplate jdbc, LeaveInitialCreditService initialCredit, LeaveCreditCorrectionService correction) {
        this.jdbc = jdbc;
        this.initialCredit = initialCredit;
        this.correction = correction;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void enqueue(EmployeeCodeGenerated event) {
        jdbc.update("INSERT INTO leave_initialization_requests(employee_id, employee_code) VALUES (?, ?) ON CONFLICT (employee_id) DO NOTHING", event.employeeId(), event.employeeCode());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void activate(EmployeeCodeGenerated event) {
        try {
            initialCredit.activate(event.employeeId(), LeaveInitialCreditService.today(), "ONBOARDING", LeaveAccrualAuditService.SYSTEM_ACTOR);
        } catch (RuntimeException e) {
            // the request row stays PENDING and the scheduler / HR retries it - the employee is never silently lost
            log.warn("Immediate leave initialization of employee {} failed and will be retried: {}", event.employeeCode(), e.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void dojChanged(DateOfJoiningChanged event) {
        correction.onDateOfJoiningChanged(event.employeeId(), event.previous(), event.corrected());
    }
}
