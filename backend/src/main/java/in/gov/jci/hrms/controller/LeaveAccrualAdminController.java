package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.LeaveAccrualOrchestrator;
import in.gov.jci.hrms.service.LeaveInitialCreditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Accrual administration for authorised HR: see who has been initialized (and who failed and why), preview what the policy would credit for a joining date, retry a failed initialization
 * and run/re-run a DUE accrual or buffer reconciliation. Nothing here accepts a balance or a credit amount - every action executes the policy and is idempotent. Employees are addressed by
 * Employee Code; no internal id is ever exposed.
 */
@RestController
@RequestMapping("/api/leave-accrual")
public class LeaveAccrualAdminController {

    public record RunRequest(@NotNull String kind, @NotNull LocalDate date) {
    }

    private final JdbcTemplate jdbc;
    private final EmployeeRepository employeeRepository;
    private final LeaveInitialCreditService initialCredit;
    private final LeaveAccrualOrchestrator orchestrator;

    public LeaveAccrualAdminController(JdbcTemplate jdbc, EmployeeRepository employeeRepository, LeaveInitialCreditService initialCredit, LeaveAccrualOrchestrator orchestrator) {
        this.jdbc = jdbc;
        this.employeeRepository = employeeRepository;
        this.initialCredit = initialCredit;
        this.orchestrator = orchestrator;
    }

    @GetMapping("/initializations")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_ACCRUAL_VIEW')")
    public List<Map<String, Object>> initializations(@RequestParam(value = "status", required = false) String status) {
        return jdbc.queryForList("SELECT r.employee_code AS \"employeeCode\", e.first_name || ' ' || e.last_name AS \"employeeName\", e.date_of_joining AS \"dateOfJoining\", "
                + "r.employment_category AS \"employmentCategory\", r.status, r.attempts, r.last_error AS \"exception\", r.processed_at AS \"processedAt\", r.created_at AS \"requestedAt\", "
                + credit("EL") + " AS \"elCredit\", " + credit("HPL") + " AS \"hplCredit\", " + credit("CL") + " AS \"clCredit\", " + credit("RH") + " AS \"rhCredit\", "
                + "(SELECT MAX(p.posted_at) FROM leave_credit_postings p WHERE p.employee_id = r.employee_id AND p.event_type = 'INITIAL_JOINING_CREDIT') AS \"postedAt\" "
                + "FROM leave_initialization_requests r JOIN employees e ON e.id = r.employee_id WHERE (CAST(? AS VARCHAR) IS NULL OR r.status = ?) ORDER BY r.created_at DESC LIMIT 500", status, status);
    }

    private static String credit(String head) {
        return "(SELECT p.credit_days FROM leave_credit_postings p JOIN leave_types t ON t.id = p.leave_type_id WHERE p.employee_id = r.employee_id AND t.code = '" + head
                + "' AND p.event_type = 'INITIAL_JOINING_CREDIT' ORDER BY p.id LIMIT 1)";
    }

    @PostMapping("/initializations/{employeeCode}/retry")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_ACCRUAL_RETRY')")
    public LeaveInitialCreditService.Outcome retry(@PathVariable String employeeCode, Authentication authentication) {
        Long employeeId = employeeRepository.findByEmployeeCode(employeeCode).orElseThrow(() -> new BusinessRuleViolationException("No employee with code " + employeeCode)).getId();
        return initialCredit.activate(employeeId, LeaveInitialCreditService.today(), "HR_RETRY", authentication.getName());
    }

    /** What the policy would credit a REGULAR joiner - pure calculation, nothing is posted. */
    @GetMapping("/preview")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_ACCRUAL_VIEW')")
    public Map<String, BigDecimal> preview(@RequestParam("dateOfJoining") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateOfJoining) {
        return LeaveInitialCreditService.initialEntitlements(dateOfJoining);
    }

    @PostMapping("/run")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_ACCRUAL_RUN')")
    public LeaveAccrualOrchestrator.RunSummary run(@Valid @RequestBody RunRequest request, Authentication authentication) {
        return switch (request.kind()) {
            case "ACCRUAL" -> orchestrator.runDue(request.date(), "HR_RUN", authentication.getName());
            case "BUFFER_RECONCILIATION" -> orchestrator.reconcileBuffers(request.date(), "HR_RUN", authentication.getName());
            default -> throw new BusinessRuleViolationException("kind must be ACCRUAL or BUFFER_RECONCILIATION");
        };
    }

    @GetMapping("/corrections")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_ACCRUAL_VIEW')")
    public List<Map<String, Object>> corrections() {
        return jdbc.queryForList("SELECT e.employee_code AS \"employeeCode\", c.previous_doj AS \"previousDateOfJoining\", c.corrected_doj AS \"correctedDateOfJoining\", "
                + "c.posted_credits AS \"postedCredits\", c.expected_credits AS \"expectedCredits\", c.status, c.created_at AS \"raisedAt\" "
                + "FROM leave_credit_correction_requirements c JOIN employees e ON e.id = c.employee_id ORDER BY c.created_at DESC LIMIT 500");
    }
}
