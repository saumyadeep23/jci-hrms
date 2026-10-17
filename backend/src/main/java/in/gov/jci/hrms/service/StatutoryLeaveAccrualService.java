package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveAuthorityState;
import in.gov.jci.hrms.entity.LeaveBalance;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.entity.StatutoryLeaveAccrualRun;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import in.gov.jci.hrms.repository.StatutoryLeaveAccrualResultRepository;
import in.gov.jci.hrms.repository.StatutoryLeaveAccrualRunRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The regular 1-January / 1-July EL and HPL half-yearly ADVANCE credit of UNIFIED_ACTIVE balances (JCI: EL 15, HPL 10 per half-year).
 *
 * Each employee is credited in its own transaction through {@link LeaveCreditPostingService}: idempotent by the authoritative (employee, head, period) posting key, so a scheduler
 * double-run, a restart, an HR re-run and a concurrent run all converge on ONE credit; one employee's failure never blocks the others and is recorded as an exception
 * (visible, retryable by simply re-running). The run is NOT time-triggered here - {@link LeaveAccrualOrchestrator} owns the schedule, the catch-up and the manual (policy-driven) run.
 *
 * Preceding-half-year adjustment: EL is reduced by 1/10 of (EOL + dies-non) days, capped at 15; HPL by 1/18 of the same qualifying days, capped at 10; Sabbatical removes its share.
 * The EL buffer rule (a 15-day credit is held in the buffer when the permanent balance is 286 or more) is applied at posting.
 */
@Service
public class StatutoryLeaveAccrualService {

    private static final BigDecimal EL_FULL = new BigDecimal("15"), HPL_FULL = new BigDecimal("10"), EL_MONTH = new BigDecimal("2.5");

    /** Gross credit, preceding-half-year reduction and the resulting net credit of one employee/head for one cycle. */
    public record Computation(BigDecimal gross, BigDecimal reduction, BigDecimal net) {
    }

    private final LeaveTypeRepository types;
    private final LeaveBalanceRepository balances;
    private final StatutoryLeaveAccrualRunRepository runs;
    private final StatutoryLeaveAccrualResultRepository results;
    private final QualifyingLeaveReductionProvider reductions;
    private final LeaveCreditPostingService postings;
    private final LeaveAccrualAuditService audit;
    private final JdbcTemplate jdbc;

    public StatutoryLeaveAccrualService(LeaveTypeRepository t, LeaveBalanceRepository b, StatutoryLeaveAccrualRunRepository r, StatutoryLeaveAccrualResultRepository rr,
                                        QualifyingLeaveReductionProvider q, LeaveCreditPostingService postings, LeaveAccrualAuditService audit, JdbcTemplate jdbc) {
        this.types = t;
        this.balances = b;
        this.runs = r;
        this.results = rr;
        this.reductions = q;
        this.postings = postings;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LeaveAdvanceLiabilityService advances;

    /** Kept for existing callers: an anonymous system run. */
    @Transactional
    public StatutoryLeaveAccrualRun run(LocalDate cycleDate, Long initiatedBy) {
        return run(cycleDate, initiatedBy, "SCHEDULER", LeaveAccrualAuditService.SYSTEM_ACTOR);
    }

    @Transactional
    public StatutoryLeaveAccrualRun run(LocalDate cycleDate, Long initiatedBy, String source, String actorName) {
        if (cycleDate.getDayOfMonth() != 1 || (cycleDate.getMonthValue() != 1 && cycleDate.getMonthValue() != 7)) {
            throw new BusinessRuleViolationException("Accrual effective date must be 01 January or 01 July");
        }
        short half = (short) (cycleDate.getMonthValue() == 1 ? 1 : 2);
        int year = cycleDate.getYear();
        for (String code : List.of("EL", "HPL")) {
            LeaveType type = types.findByCode(code).orElseThrow(() -> new BusinessRuleViolationException(code + " leave type is not configured"));
            Long runId = postings.ensureRun(type.getId(), year, half, cycleDate, initiatedBy);
            StatutoryLeaveAccrualRun run = runs.findById(runId).orElseThrow();

            // a new calendar year: roll every verified (UNIFIED_ACTIVE) balance of the previous year into its new row first; legacy / reconciliation-required balances are never touched
            int provisionFailures = 0;
            for (LeaveBalance prior : balances.findByLeaveTypeIdAndYearAndAuthorityState(type.getId(), year - 1, LeaveAuthorityState.UNIFIED_ACTIVE)) {
                try {
                    postings.provisionYearRow(prior.getEmployee().getId(), type.getId(), year);
                } catch (RuntimeException e) {
                    provisionFailures++;
                    audit.record("ACCRUAL_EXCEPTION", prior.getEmployee().getId(), "ACCRUAL_RUN", String.valueOf(run.getId()), "YEAR_ROW_FAILED", e.getMessage());
                }
            }
            int posted = 0, skipped = 0, failed = provisionFailures;
            for (LeaveBalance b : balances.findByLeaveTypeIdAndYearAndAuthorityState(type.getId(), year, LeaveAuthorityState.UNIFIED_ACTIVE)) {
                Long employeeId = b.getEmployee().getId();
                try {
                    if (results.existsByEmployeeIdAndLeaveTypeIdAndCycleYearAndHalfYear(employeeId, type.getId(), year, half)) {
                        skipped++;
                        continue;
                    }
                    Computation c = compute(b.getEmployee(), code, cycleDate);
                    String calc = "gross " + c.gross() + " - reduction " + c.reduction() + " (1/" + ("EL".equals(code) ? "10" : "18") + " of EOL + dies-non, sabbatical share; cap "
                            + ("EL".equals(code) ? EL_FULL : HPL_FULL) + ")";
                    LeaveCreditPostingService.Result r = postings.post(new LeaveCreditPostingService.Posting(employeeId, code, "REGULAR_HALF_YEAR_CREDIT",
                            LeaveCreditCalculator.halfYearOf(cycleDate).key(), year, c.gross(), c.reduction(), c.net(), cycleDate, b.getEmployee().getDateOfJoining(), cycleDate, source, actorName, calc,
                            run.getId(), (int) half,
                            // Policy 4.2.5(a)(vii): Leave Not Due is HPL taken in advance - debited against the HPL credited afterwards (inside the same transaction as the posting)
                            "HPL".equals(code) && advances != null ? net -> net.subtract(advances.settleAgainstCredit(employeeId, net, "HPL-ACCRUAL-" + run.getId() + "-" + employeeId)) : null));
                    if (r.outcome() == LeaveCreditPostingService.Outcome.POSTED) {
                        posted++;
                    } else {
                        skipped++;
                        audit.record("DUPLICATE_SUPPRESSED", employeeId, "ACCRUAL_RUN", String.valueOf(run.getId()), "ALREADY_POSTED", code + " " + LeaveCreditCalculator.halfYearOf(cycleDate).key());
                    }
                } catch (RuntimeException e) {
                    failed++;
                    audit.record("ACCRUAL_EXCEPTION", employeeId, "ACCRUAL_RUN", String.valueOf(run.getId()), "POSTING_FAILED", code + ": " + e.getMessage());
                }
            }
            jdbc.update("UPDATE statutory_leave_accrual_runs SET status = ?, completed_at = now(), posted_count = posted_count + ?, skipped_count = skipped_count + ?, failed_count = ? WHERE id = ?",
                    failed == 0 ? "COMPLETED" : "PARTIAL", posted, skipped, failed, run.getId());
            audit.record("ACCRUAL_RUN", null, "ACCRUAL_RUN", String.valueOf(run.getId()), failed == 0 ? "COMPLETED" : "PARTIAL",
                    code + " " + LeaveCreditCalculator.halfYearOf(cycleDate).key() + ": posted " + posted + ", skipped " + skipped + ", failed " + failed + " (" + source + ")");
        }
        LeaveType el = types.findByCode("EL").orElseThrow();
        return runs.findByLeaveTypeIdAndCycleYearAndHalfYear(el.getId(), year, half).orElseThrow();
    }

    /** Gross half-year credit for the employee's DOJ, less the preceding-half-year adjustments (never below zero). */
    public Computation compute(Employee employee, String code, LocalDate cycleDate) {
        short half = (short) (cycleDate.getMonthValue() == 1 ? 1 : 2);
        BigDecimal gross = creditFor(code, employee.getDateOfJoining(), cycleDate);
        LocalDate priorStart = half == 1 ? LocalDate.of(cycleDate.getYear() - 1, 7, 1) : LocalDate.of(cycleDate.getYear(), 1, 1);
        LocalDate priorEnd = half == 1 ? LocalDate.of(cycleDate.getYear() - 1, 12, 31) : LocalDate.of(cycleDate.getYear(), 6, 30);
        BigDecimal full = "EL".equals(code) ? EL_FULL : HPL_FULL;
        // Policy 4.2.2(ii): EL is reduced by 1/10 of EOL and/or dies-non. Policy 4.2.3(iv): HPL is reduced by 1/18 of dies-non / suspension treated as dies-non ONLY - ordinary EOL
        // is not part of the HPL rule (4.2.3(i): service for HPL includes EOL). The two rules are kept apart on purpose.
        BigDecimal diesNon = reductions.diesNonDays(employee, priorStart, priorEnd);
        BigDecimal qualifying = "EL".equals(code) ? reductions.qualifyingDays(employee, priorStart, priorEnd).add(diesNon) : diesNon;
        BigDecimal reduction = qualifying.divide("EL".equals(code) ? BigDecimal.TEN : new BigDecimal("18"), 8, RoundingMode.HALF_UP).min(full);
        // Sabbatical Leave earns neither EL nor HPL: the sabbatical share of the previous half-year removes the same share of the full half-yearly credit
        BigDecimal sabbatical = reductions.sabbaticalDays(employee, priorStart, priorEnd);
        if (sabbatical.signum() > 0) {
            long halfYearDays = ChronoUnit.DAYS.between(priorStart, priorEnd) + 1;
            reduction = reduction.add(sabbatical.multiply(full).divide(BigDecimal.valueOf(halfYearDays), 8, RoundingMode.HALF_UP)).min(full);
        }
        return new Computation(gross, reduction, gross.subtract(reduction).max(BigDecimal.ZERO));
    }

    public static BigDecimal creditFor(String code, LocalDate joining, LocalDate cycle) {
        BigDecimal full = "EL".equals(code) ? EL_FULL : HPL_FULL;
        if (joining == null || !joining.isAfter(cycle)) {
            return full;
        }
        LocalDate end = cycle.getMonthValue() == 1 ? LocalDate.of(cycle.getYear(), 6, 30) : LocalDate.of(cycle.getYear(), 12, 31);
        if (joining.isAfter(end)) {
            return BigDecimal.ZERO;
        }
        LocalDate first = joining.getDayOfMonth() == 1 ? joining.withDayOfMonth(1) : joining.plusMonths(1).withDayOfMonth(1);
        if (first.isAfter(end)) {
            return BigDecimal.ZERO;
        }
        long months = ChronoUnit.MONTHS.between(first.withDayOfMonth(1), end.withDayOfMonth(1)) + 1;
        return "EL".equals(code) ? EL_MONTH.multiply(BigDecimal.valueOf(months)) : new BigDecimal("5").multiply(BigDecimal.valueOf(months)).divide(new BigDecimal("3"), 8, RoundingMode.HALF_UP);
    }
}
