package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.LeaveCreditCalculator.HalfYear;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * New-joiner Leave initialization. The operational trigger is the persistence of the Employee Code (successful onboarding); the ENTITLEMENT is calculated from the authoritative Date of
 * Joining - so a code generated days after the DOJ loses nothing, and the code-generation date only decides how many LATER periods (if the delay crossed a 1-Jan / 1-Jul) must also be
 * credited because the scheduled run happened before the employee existed.
 *
 * Reliability: {@code leave_initialization_requests} is written in the SAME transaction as the employee (see LeaveInitializationListener) - an employee cannot exist without it. It is
 * processed right after commit and retried (scheduler / HR) until POSTED or NOT_ELIGIBLE; a failure leaves a FAILED row with the reason, visible to HR - never a silent loss. Every posting
 * is idempotent (see LeaveCreditPostingService), so a duplicate delivery, a restart or a concurrent attempt yields exactly one credit per head/period. Only REGULAR employees receive
 * these entitlements; CONTRACTUAL / OUTSOURCED / CASUAL keep their own policy-rule entitlements. Employees that already existed at the cut-over (migrated) have no request row and are
 * NEVER initialized from a historical DOJ - they enter through LEGACY -> RECONCILIATION_REQUIRED -> VERIFIED -> UNIFIED_ACTIVE.
 */
@Service
public class LeaveInitialCreditService {

    private static final Logger log = LoggerFactory.getLogger(LeaveInitialCreditService.class);
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    public record Outcome(String status, String message) {
    }

    private final JdbcTemplate jdbc;
    private final EmployeeRepository employeeRepository;
    private final EmployeeEmploymentCategoryRepository categoryRepository;
    private final LeaveCreditPostingService postings;
    private final StatutoryLeaveAccrualService accrual;
    private final LeaveAccrualAuditService audit;

    public LeaveInitialCreditService(JdbcTemplate jdbc, EmployeeRepository employeeRepository, EmployeeEmploymentCategoryRepository categoryRepository, LeaveCreditPostingService postings,
                                     StatutoryLeaveAccrualService accrual, LeaveAccrualAuditService audit) {
        this.jdbc = jdbc;
        this.employeeRepository = employeeRepository;
        this.categoryRepository = categoryRepository;
        this.postings = postings;
        this.accrual = accrual;
        this.audit = audit;
    }

    /** The initial entitlements of a joiner on {@code doj}, keyed "HEAD|PERIOD" - the single source for posting, preview and DOJ-correction comparison. */
    public static Map<String, BigDecimal> initialEntitlements(LocalDate doj) {
        HalfYear h = LeaveCreditCalculator.halfYearOf(doj);
        Map<String, BigDecimal> m = new LinkedHashMap<>();
        m.put("EL|" + h.key(), LeaveCreditCalculator.elCredit(doj, h));
        m.put("HPL|" + h.key(), LeaveCreditCalculator.hplCredit(doj, h));
        m.put("CL|" + LeaveCreditCalculator.calendarYearKey(doj.getYear()), LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.CL_ANNUAL, doj, doj.getYear()));
        m.put("RH|" + LeaveCreditCalculator.calendarYearKey(doj.getYear()), LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.RH_ANNUAL, doj, doj.getYear()));
        return m;
    }

    /** Process the initialization request of an employee (idempotent; safe to deliver twice or concurrently). */
    public Outcome activate(Long employeeId, LocalDate activationDate, String source, String actorName) {
        List<Long> claimed = jdbc.queryForList("UPDATE leave_initialization_requests SET attempts = attempts + 1, activation_date = COALESCE(activation_date, ?) "
                + "WHERE employee_id = ? AND status IN ('PENDING','FAILED') RETURNING id", Long.class, java.sql.Date.valueOf(activationDate), employeeId);
        if (claimed.isEmpty()) {
            List<String> status = jdbc.queryForList("SELECT status FROM leave_initialization_requests WHERE employee_id = ?", String.class, employeeId);
            if (status.isEmpty()) {
                return new Outcome("NO_REQUEST", "no initialization request exists for this employee (existing / migrated employees are not initialized)");
            }
            audit.record("DUPLICATE_SUPPRESSED", employeeId, "INITIALIZATION", String.valueOf(employeeId), status.get(0), "activation delivered again");
            return new Outcome(status.get(0), "already processed");
        }
        Employee employee = employeeRepository.findById(employeeId).orElse(null);
        if (employee == null || employee.getDateOfJoining() == null) {
            return finish(employeeId, "FAILED", employee == null ? "EMPLOYEE_NOT_FOUND" : "DATE_OF_JOINING_MISSING", null);
        }
        EmploymentCategory category = categoryRepository.findByEmployeeId(employeeId).map(c -> c.getEmploymentCategory()).orElse(null);
        if (category == null) {
            return finish(employeeId, "FAILED", "EMPLOYMENT_CATEGORY_NOT_RECORDED", null);
        }
        if (category != EmploymentCategory.REGULAR) {
            audit.record("INITIALIZATION_NOT_ELIGIBLE", employeeId, "INITIALIZATION", String.valueOf(employeeId), category.name(), "regular CL/RH/EL/HPL entitlements apply to REGULAR employees only");
            return finish(employeeId, "NOT_ELIGIBLE", category.name(), category.name());
        }
        audit.record("ONBOARDING_ACTIVATION", employeeId, "INITIALIZATION", String.valueOf(employeeId), "STARTED", "DOJ " + employee.getDateOfJoining() + ", activation " + activationDate + ", " + category);

        LocalDate doj = employee.getDateOfJoining();
        List<String> errors = new ArrayList<>();
        int posted = 0;
        for (LeaveCreditPostingService.Posting p : plan(employee, doj, activationDate, source, actorName)) {
            try {
                LeaveCreditPostingService.Result r = postings.post(p);
                if (r.outcome() == LeaveCreditPostingService.Outcome.POSTED) {
                    posted++;
                    audit.record("INITIAL_CREDIT_POSTED", employeeId, "LEAVE_CREDIT", p.leaveCode() + "|" + p.periodKey(), p.eventType(), p.leaveCode() + " " + r.credited() + " (" + p.calculation() + ")");
                } else {
                    audit.record("DUPLICATE_SUPPRESSED", employeeId, "LEAVE_CREDIT", p.leaveCode() + "|" + p.periodKey(), "ALREADY_POSTED", p.eventType());
                }
            } catch (RuntimeException e) {
                errors.add(p.leaveCode() + " " + p.periodKey() + ": " + e.getMessage());
                audit.record("ACCRUAL_EXCEPTION", employeeId, "LEAVE_CREDIT", p.leaveCode() + "|" + p.periodKey(), "POSTING_FAILED", e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            return finish(employeeId, "FAILED", String.join("; ", errors), category.name());
        }
        audit.record("INITIALIZATION_COMPLETED", employeeId, "INITIALIZATION", String.valueOf(employeeId), "POSTED", posted + " credit(s) posted");
        return finish(employeeId, "POSTED", null, category.name());
    }

    /** Every posting due for a REGULAR joiner: the initial credits of the DOJ's half-year / calendar year, plus the full credits of any later period the delay crossed. */
    List<LeaveCreditPostingService.Posting> plan(Employee employee, LocalDate doj, LocalDate activationDate, String source, String actorName) {
        List<LeaveCreditPostingService.Posting> plan = new ArrayList<>();
        Long id = employee.getId();
        HalfYear first = LeaveCreditCalculator.halfYearOf(doj);
        int months = LeaveCreditCalculator.completedMonths(doj, first);
        for (String code : List.of("EL", "HPL")) {
            BigDecimal credit = "EL".equals(code) ? LeaveCreditCalculator.elCredit(doj, first) : LeaveCreditCalculator.hplCredit(doj, first);
            String calc = "DOJ " + doj + "; " + months + " completed calendar month(s) of " + first.key() + " x " + ("EL".equals(code) ? "2.5" : "5/3") + " = " + credit;
            plan.add(new LeaveCreditPostingService.Posting(id, code, "INITIAL_JOINING_CREDIT", first.key(), first.year(), credit, BigDecimal.ZERO, credit, doj, doj, activationDate, source, actorName,
                    calc, null, null, null));
        }
        for (HalfYear h = first.next(); !h.start().isAfter(activationDate); h = h.next()) {
            for (String code : List.of("EL", "HPL")) {
                StatutoryLeaveAccrualService.Computation c = accrual.compute(employee, code, h.start());
                plan.add(new LeaveCreditPostingService.Posting(id, code, "REGULAR_HALF_YEAR_CREDIT", h.key(), h.year(), c.gross(), c.reduction(), c.net(), h.start(), doj, activationDate, source,
                        actorName, "catch-up: the " + h.start() + " cycle ran before the employee existed; full half-year credit", null, null, null));
            }
        }
        for (Map.Entry<String, BigDecimal> annual : Map.of("CL", LeaveCreditCalculator.CL_ANNUAL, "RH", LeaveCreditCalculator.RH_ANNUAL).entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            BigDecimal credit = LeaveCreditCalculator.leaveCardCredit(annual.getValue(), doj, doj.getYear());
            long days = LeaveCreditCalculator.eligibleDaysInYear(doj, doj.getYear());
            String calc = "DOJ " + doj + "; " + annual.getValue() + " x " + days + "/" + java.time.Year.of(doj.getYear()).length() + " eligible calendar days (DOJ counts) = "
                    + annual.getValue().multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(java.time.Year.of(doj.getYear()).length()), 4, java.math.RoundingMode.HALF_UP) + " -> nearest integer " + credit;
            plan.add(new LeaveCreditPostingService.Posting(id, annual.getKey(), "INITIAL_JOINING_CREDIT", LeaveCreditCalculator.calendarYearKey(doj.getYear()), doj.getYear(), credit, BigDecimal.ZERO, credit,
                    doj, doj, activationDate, source, actorName, calc, null, null, null));
        }
        for (int y = doj.getYear() + 1; !LocalDate.of(y, 1, 1).isAfter(activationDate); y++) {
            for (String code : List.of("CL", "RH")) {
                BigDecimal annual = "CL".equals(code) ? LeaveCreditCalculator.CL_ANNUAL : LeaveCreditCalculator.RH_ANNUAL;
                plan.add(new LeaveCreditPostingService.Posting(id, code, "ANNUAL_CREDIT", LeaveCreditCalculator.calendarYearKey(y), y, annual, BigDecimal.ZERO, annual, LocalDate.of(y, 1, 1), doj,
                        activationDate, source, actorName, "catch-up: the 1-Jan " + y + " credit ran before the employee existed; annual Leave Card entitlement", null, null, null));
            }
        }
        return plan;
    }

    private Outcome finish(Long employeeId, String status, String error, String category) {
        jdbc.update("UPDATE leave_initialization_requests SET status = ?, last_error = ?, employment_category = COALESCE(?, employment_category), processed_at = now() WHERE employee_id = ?",
                status, error == null ? null : error.length() > 500 ? error.substring(0, 500) : error, category, employeeId);
        if ("FAILED".equals(status)) {
            audit.record("INITIALIZATION_FAILED", employeeId, "INITIALIZATION", String.valueOf(employeeId), "RETRY_REQUIRED", error);
        }
        return new Outcome(status, error);
    }

    /** Retry every PENDING / FAILED request older than {@code minAgeSeconds} (the scheduler's job; HR retries a single employee through activate()). */
    public int retryDue(int minAgeSeconds, LocalDate today) {
        List<Long> due = jdbc.queryForList("SELECT employee_id FROM leave_initialization_requests WHERE status IN ('PENDING','FAILED') AND created_at < now() - make_interval(secs => ?) ORDER BY created_at",
                Long.class, minAgeSeconds);
        int done = 0;
        for (Long employeeId : due) {
            try {
                activate(employeeId, today, "SCHEDULER", LeaveAccrualAuditService.SYSTEM_ACTOR);
                done++;
            } catch (RuntimeException e) {
                log.warn("Leave initialization retry for employee {} failed: {}", employeeId, e.getMessage());
            }
        }
        return done;
    }

    public static LocalDate today() {
        return LocalDate.now(IST);
    }
}
