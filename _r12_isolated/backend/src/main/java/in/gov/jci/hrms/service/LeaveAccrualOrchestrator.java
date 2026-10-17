package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.LeaveAuthorityState;
import in.gov.jci.hrms.entity.LeaveBalance;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The authoritative accrual EVENTS and who fires them:
 *
 *   01 JAN  CL / RH annual entitlement, EL 15 / HPL 10 half-year advance      (runDue)
 *   01 JUL  EL 15 / HPL 10 half-year advance (no CL / RH)                      (runDue)
 *   30 JUN, 31 DEC  EL buffer reconciliation (merge up to 300, lapse the rest) (reconcileBuffers)
 *
 * Nothing depends on a cron alone: every credit is an idempotent posting recorded in leave_credit_postings / statutory_leave_accrual_results, so the schedule, a start-up catch-up, an
 * HR "run due" and a retry are the same safe operation. The manual entry points run the POLICY - there is no way to type a balance or to "credit 15 EL to everybody".
 * The catch-up job is OFF by default (hrms.leave.accrual.catch-up-enabled) so that a development server pointed at a shared database never credits by itself; production enables it.
 */
@Service
public class LeaveAccrualOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(LeaveAccrualOrchestrator.class);

    public record RunSummary(String kind, LocalDate cycleDate, int posted, int skipped, int failed, List<String> exceptions) {
    }

    private final StatutoryLeaveAccrualService accrual;
    private final LeaveAnnualCreditService annualCredit;
    private final ElBufferReconciliationService bufferReconciliation;
    private final LeaveInitialCreditService initialCredit;
    private final LeaveBalanceRepository balances;
    private final LeaveTypeRepository types;
    private final LeaveAccrualAuditService audit;
    private final JdbcTemplate jdbc;

    @Value("${hrms.leave.accrual.catch-up-enabled:false}")
    private boolean catchUpEnabled;
    @Value("${hrms.leave.accrual.retry-enabled:true}")
    private boolean retryEnabled;

    public LeaveAccrualOrchestrator(StatutoryLeaveAccrualService accrual, LeaveAnnualCreditService annualCredit, ElBufferReconciliationService bufferReconciliation,
                                    LeaveInitialCreditService initialCredit, LeaveBalanceRepository balances, LeaveTypeRepository types, LeaveAccrualAuditService audit, JdbcTemplate jdbc) {
        this.accrual = accrual;
        this.annualCredit = annualCredit;
        this.bufferReconciliation = bufferReconciliation;
        this.initialCredit = initialCredit;
        this.balances = balances;
        this.types = types;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    /** Runs the credits due on 1 January or 1 July. Safe to call any number of times, concurrently or not. */
    public RunSummary runDue(LocalDate cycleDate, String source, String actorName) {
        if (cycleDate.getDayOfMonth() != 1 || (cycleDate.getMonthValue() != 1 && cycleDate.getMonthValue() != 7)) {
            throw new BusinessRuleViolationException("A due accrual can only be run for 01 January or 01 July");
        }
        List<String> exceptions = new ArrayList<>();
        accrual.run(cycleDate, null, source, actorName);
        int posted = 0, skipped = 0, failed = 0;
        for (String code : List.of("EL", "HPL")) {
            Long typeId = types.findByCode(code).orElseThrow().getId();
            int half = cycleDate.getMonthValue() == 1 ? 1 : 2;
            List<java.util.Map<String, Object>> rows = jdbc.queryForList("SELECT posted_count, skipped_count, failed_count FROM statutory_leave_accrual_runs WHERE leave_type_id = ? AND cycle_year = ? AND half_year = ?",
                    typeId, cycleDate.getYear(), half);
            if (!rows.isEmpty()) {
                posted += ((Number) rows.get(0).get("posted_count")).intValue();
                skipped += ((Number) rows.get(0).get("skipped_count")).intValue();
                failed += ((Number) rows.get(0).get("failed_count")).intValue();
            }
        }
        if (cycleDate.getMonthValue() == 1) {
            LeaveAnnualCreditService.Summary s = annualCredit.run(cycleDate.getYear(), source, actorName);
            posted += s.posted();
            skipped += s.skipped();
            failed += s.failed();
            exceptions.addAll(s.exceptions());
        }
        return new RunSummary("ACCRUAL", cycleDate, posted, skipped, failed, exceptions);
    }

    /** 30 June / 31 December: merge each EL buffer into the permanent balance up to the 300-day ceiling; the excess lapses. Idempotent per employee and half-year. */
    public RunSummary reconcileBuffers(LocalDate date, String source, String actorName) {
        boolean june = date.getMonthValue() == 6 && date.getDayOfMonth() == 30;
        boolean december = date.getMonthValue() == 12 && date.getDayOfMonth() == 31;
        if (!june && !december) {
            throw new BusinessRuleViolationException("EL buffer reconciliation can only be run for 30 June or 31 December");
        }
        short half = (short) (june ? 1 : 2);
        LeaveType el = types.findByCode("EL").orElseThrow(() -> new BusinessRuleViolationException("EL leave type is not configured"));
        int posted = 0, failed = 0;
        List<String> exceptions = new ArrayList<>();
        for (LeaveBalance b : balances.findByLeaveTypeIdAndYearAndAuthorityState(el.getId(), date.getYear(), LeaveAuthorityState.UNIFIED_ACTIVE)) {
            try {
                bufferReconciliation.reconcile(b.getEmployee().getId(), el.getId(), date.getYear(), half, date);
                posted++;
            } catch (RuntimeException e) {
                failed++;
                exceptions.add(b.getEmployee().getId() + ": " + e.getMessage());
                audit.record("ACCRUAL_EXCEPTION", b.getEmployee().getId(), "BUFFER_RECONCILIATION", date.toString(), "FAILED", e.getMessage());
            }
        }
        audit.record("BUFFER_RECONCILIATION_RUN", null, "BUFFER_RECONCILIATION", date.toString(), failed == 0 ? "COMPLETED" : "PARTIAL", "processed " + posted + ", failed " + failed + " (" + source + ")");
        return new RunSummary("BUFFER_RECONCILIATION", date, posted, 0, failed, exceptions);
    }

    // ---- schedule ----------------------------------------------------------------------------------------------------------------------------

    @Scheduled(cron = "0 0 0 1 1,7 *")
    public void scheduledCycle() {
        RunSummary s = runDue(LocalDate.now(LeaveInitialCreditService.IST), "SCHEDULER", LeaveAccrualAuditService.SYSTEM_ACTOR);
        log.info("Scheduled leave accrual {}: posted {}, skipped {}, failed {}", s.cycleDate(), s.posted(), s.skipped(), s.failed());
    }

    @Scheduled(cron = "0 30 23 30 6 *")
    public void scheduledJuneReconciliation() {
        reconcileBuffers(LocalDate.now(LeaveInitialCreditService.IST), "SCHEDULER", LeaveAccrualAuditService.SYSTEM_ACTOR);
    }

    @Scheduled(cron = "0 30 23 31 12 *")
    public void scheduledDecemberReconciliation() {
        reconcileBuffers(LocalDate.now(LeaveInitialCreditService.IST), "SCHEDULER", LeaveAccrualAuditService.SYSTEM_ACTOR);
    }

    /** New-joiner requests that could not be initialized at once (or whose process died) are retried until POSTED / NOT_ELIGIBLE. */
    @Scheduled(fixedDelayString = "${hrms.leave.accrual.retry-interval-ms:300000}", initialDelayString = "${hrms.leave.accrual.retry-initial-delay-ms:120000}")
    public void retryPendingInitializations() {
        if (retryEnabled) {
            initialCredit.retryDue(60, LeaveInitialCreditService.today());
        }
    }

    /** Daily safety net for a server that was down over 1 Jan / 1 Jul / 30 Jun / 31 Dec: re-runs the (idempotent) events whose date has passed. Disabled unless explicitly enabled. */
    @Scheduled(cron = "0 15 1 * * *")
    public void catchUp() {
        if (!catchUpEnabled) {
            return;
        }
        catchUp(LocalDate.now(LeaveInitialCreditService.IST));
    }

    public void catchUp(LocalDate today) {
        LeaveCreditCalculator.HalfYear current = LeaveCreditCalculator.halfYearOf(today);
        runDue(current.start(), "SCHEDULER", LeaveAccrualAuditService.SYSTEM_ACTOR);
        LocalDate previousEnd = current.start().minusDays(1);
        reconcileBuffers(previousEnd, "SCHEDULER", LeaveAccrualAuditService.SYSTEM_ACTOR);
    }
}
