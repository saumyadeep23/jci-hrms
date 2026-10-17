package in.gov.jci.hrms.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 1 January: the CL (8) and RH (2) annual Leave Card entitlements of every REGULAR employee already in service. CL/RH are NON-ACCUMULATIVE calendar-year entitlements: they lapse at
 * year-end (each year has its own balance row), never carry forward, are never encashable and never enter the statutory EL/HPL accumulation. 1 July credits neither.
 *
 * Idempotent per employee/head/year through {@link LeaveCreditPostingService}; a joiner of that very year was already credited by the initial joining credit (same period key) and is skipped.
 * A failure of one employee is recorded as an exception and does not stop the others.
 */
@Service
public class LeaveAnnualCreditService {

    public record Summary(int posted, int skipped, int failed, List<String> exceptions) {
    }

    private final JdbcTemplate jdbc;
    private final LeaveCreditPostingService postings;
    private final LeaveAccrualAuditService audit;

    public LeaveAnnualCreditService(JdbcTemplate jdbc, LeaveCreditPostingService postings, LeaveAccrualAuditService audit) {
        this.jdbc = jdbc;
        this.postings = postings;
        this.audit = audit;
    }

    public Summary run(int year, String source, String actorName) {
        LocalDate cycle = LocalDate.of(year, 1, 1);
        List<Long> employeeIds = jdbc.queryForList("SELECT e.id FROM employees e JOIN employee_employment_categories c ON c.employee_id = e.id WHERE e.deleted_at IS NULL "
                + "AND c.employment_category = 'REGULAR' AND e.status IN ('ACTIVE','ON_PROBATION','ON_LEAVE','SUSPENDED') AND e.date_of_joining <= ? ORDER BY e.id", Long.class, java.sql.Date.valueOf(cycle));
        int posted = 0, skipped = 0, failed = 0;
        List<String> exceptions = new ArrayList<>();
        for (Long employeeId : employeeIds) {
            LocalDate doj = jdbc.queryForObject("SELECT date_of_joining FROM employees WHERE id = ?", LocalDate.class, employeeId);
            for (String code : List.of("CL", "RH")) {
                BigDecimal annual = "CL".equals(code) ? LeaveCreditCalculator.CL_ANNUAL : LeaveCreditCalculator.RH_ANNUAL;
                BigDecimal credit = LeaveCreditCalculator.leaveCardCredit(annual, doj, year);
                try {
                    LeaveCreditPostingService.Result r = postings.post(new LeaveCreditPostingService.Posting(employeeId, code, "ANNUAL_CREDIT", LeaveCreditCalculator.calendarYearKey(year), year, credit,
                            BigDecimal.ZERO, credit, cycle, doj, cycle, source, actorName, "annual Leave Card entitlement " + annual + " for calendar year " + year + " (non-accumulative)", null, null, null));
                    if (r.outcome() == LeaveCreditPostingService.Outcome.POSTED) {
                        posted++;
                    } else {
                        skipped++;
                    }
                } catch (RuntimeException e) {
                    failed++;
                    exceptions.add(employeeId + " " + code + ": " + e.getMessage());
                    audit.record("ACCRUAL_EXCEPTION", employeeId, "LEAVE_CREDIT", code + "|" + LeaveCreditCalculator.calendarYearKey(year), "POSTING_FAILED", e.getMessage());
                }
            }
        }
        audit.record("ACCRUAL_RUN", null, "LEAVE_CARD_ANNUAL", String.valueOf(year), failed == 0 ? "COMPLETED" : "PARTIAL", "CL/RH " + year + ": posted " + posted + ", skipped " + skipped + ", failed " + failed + " (" + source + ")");
        return new Summary(posted, skipped, failed, exceptions);
    }
}
