package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveAuthorityState;
import in.gov.jci.hrms.entity.LeaveBalance;
import in.gov.jci.hrms.entity.LeaveLedgerEntry;
import in.gov.jci.hrms.entity.LeaveLedgerSource;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * THE posting boundary of a leave credit. One call = one employee, one leave head, one entitlement period, in its OWN transaction:
 *
 *  1. a transaction-scoped advisory lock on (employee, head, period) serialises every path that could credit it - onboarding activation, the Jan/Jul scheduler, an HR retry;
 *  2. leave_credit_postings (UNIQUE employee + head + period, whatever the event) is checked: already credited -> ALREADY_POSTED, nothing is written (so a duplicate delivery, a restart,
 *     a scheduler re-run or a concurrent attempt can never credit twice, and an initial joining credit and the regular credit of the same half-year exclude each other);
 *  3. otherwise the credit is an immutable LEDGER transaction (EL/HPL through the statutory ledger with buffer semantics; CL/RH as a Leave Card annual credit) and the projection
 *     (leave_balances) moves with it - never a bare "balance = balance + x";
 *  4. the posting record keeps the inputs, the DOJ (entitlement basis), the trigger date (when it was actually initiated), the policy version and the actor. The database UNIQUE
 *     key is the final guard - Java "exists" checks are only an optimisation.
 * Migrated (LEGACY / RECONCILIATION_REQUIRED) statutory balances are never credited here: they fail with STATUTORY_LEAVE_RECONCILIATION_REQUIRED and wait for the take-on exercise.
 */
@Service
public class LeaveCreditPostingService {

    static final int LOCK_POSTING = 122;
    static final int LOCK_YEAR_ROW = 123;
    private static final BigDecimal EL_BUFFER_THRESHOLD = new BigDecimal("286");

    public enum Outcome { POSTED, ALREADY_POSTED }

    public record Posting(Long employeeId, String leaveCode, String eventType, String periodKey, int balanceYear, BigDecimal grossDays, BigDecimal reductionDays, BigDecimal creditDays,
                          LocalDate effectiveDate, LocalDate dateOfJoining, LocalDate triggerDate, String source, String actorName, String calculation,
                          Long runId, Integer halfYear, UnaryOperator<BigDecimal> creditAdjuster) {
    }

    public record Result(Outcome outcome, Long ledgerEntryId, BigDecimal credited) {
    }

    private final JdbcTemplate jdbc;
    private final EmployeeRepository employeeRepository;
    private final LeaveTypeRepository typeRepository;
    private final LeaveBalanceRepository balanceRepository;
    private final LeaveLedgerEntryRepository ledgerRepository;
    private final StatutoryLeaveLedgerService statutoryLedger;

    public LeaveCreditPostingService(JdbcTemplate jdbc, EmployeeRepository employeeRepository, LeaveTypeRepository typeRepository, LeaveBalanceRepository balanceRepository,
                                     LeaveLedgerEntryRepository ledgerRepository, StatutoryLeaveLedgerService statutoryLedger) {
        this.jdbc = jdbc;
        this.employeeRepository = employeeRepository;
        this.typeRepository = typeRepository;
        this.balanceRepository = balanceRepository;
        this.ledgerRepository = ledgerRepository;
        this.statutoryLedger = statutoryLedger;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Result post(Posting p) {
        LeaveType type = typeRepository.findByCode(p.leaveCode()).orElseThrow(() -> new BusinessRuleViolationException(p.leaveCode() + " leave type is not configured"));
        lock(LOCK_POSTING, p.employeeId(), type.getId(), p.periodKey());
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM leave_credit_postings WHERE employee_id = ? AND leave_type_id = ? AND period_key = ?", Integer.class,
                p.employeeId(), type.getId(), p.periodKey());
        if (existing != null && existing > 0) {
            return new Result(Outcome.ALREADY_POSTED, null, BigDecimal.ZERO);
        }
        Employee employee = employeeRepository.findById(p.employeeId()).orElseThrow(() -> new BusinessRuleViolationException("Employee not found"));
        BigDecimal credit = p.creditAdjuster() == null ? p.creditDays() : p.creditAdjuster().apply(p.creditDays());
        LeaveLedgerEntry entry = null;
        boolean statutory = "EL".equals(p.leaveCode()) || "HPL".equals(p.leaveCode());
        if (credit.signum() > 0) {
            String description = describe(p, credit);
            entry = statutory ? postStatutory(p, employee, type, credit, description) : postLeaveCard(p, employee, type, credit, description);
        } else if (statutory) {
            // a zero half-year credit (e.g. joining on 31 December) still opens the verified EL/HPL row so the employee enters the next regular cycle
            ensureStatutoryRow(employee, type, p.balanceYear());
        }
        jdbc.update("INSERT INTO leave_credit_postings(employee_id, leave_type_id, period_key, event_type, credit_days, gross_days, reduction_days, effective_date, date_of_joining, trigger_date, "
                        + "policy_version, calculation, ledger_entry_id, source, actor_name) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                p.employeeId(), type.getId(), p.periodKey(), p.eventType(), credit, p.grossDays(), p.reductionDays(), java.sql.Date.valueOf(p.effectiveDate()),
                p.dateOfJoining() == null ? null : java.sql.Date.valueOf(p.dateOfJoining()), java.sql.Date.valueOf(p.triggerDate()), LeaveCreditCalculator.POLICY_VERSION, p.calculation(),
                entry == null ? null : entry.getId(), p.source(), p.actorName());
        if (p.runId() != null && p.halfYear() != null) {
            jdbc.update("INSERT INTO statutory_leave_accrual_results(run_id, employee_id, leave_type_id, cycle_year, half_year, status, gross_credit, reduction_days, net_credit, ledger_entry_id) "
                            + "VALUES (?,?,?,?,?, 'POSTED', ?,?,?,?) ON CONFLICT DO NOTHING",
                    p.runId(), p.employeeId(), type.getId(), p.balanceYear(), p.halfYear(), p.grossDays(), p.reductionDays(), credit, entry == null ? null : entry.getId());
        }
        return new Result(Outcome.POSTED, entry == null ? null : entry.getId(), credit);
    }

    private LeaveLedgerEntry postStatutory(Posting p, Employee employee, LeaveType type, BigDecimal credit, String description) {
        LeaveBalance balance = ensureStatutoryRow(employee, type, p.balanceYear());
        BigDecimal buffer = "EL".equals(p.leaveCode()) && balance.getPermanentBalance().compareTo(EL_BUFFER_THRESHOLD) >= 0 ? credit : BigDecimal.ZERO;
        LeaveLedgerSource source = "INITIAL_JOINING_CREDIT".equals(p.eventType()) ? LeaveLedgerSource.INITIAL_JOINING_CREDIT
                : "EL".equals(p.leaveCode()) ? LeaveLedgerSource.EL_SEMI_ANNUAL_ACCRUAL : LeaveLedgerSource.HPL_SEMI_ANNUAL_ACCRUAL;
        return statutoryLedger.credit(balance, credit.subtract(buffer), buffer, p.effectiveDate(), source, p.runId(), description);
    }

    /** CL / RH: a non-accumulative calendar-year Leave Card entitlement - never statutory accumulation, never carried forward, never encashable. */
    private LeaveLedgerEntry postLeaveCard(Posting p, Employee employee, LeaveType type, BigDecimal credit, String description) {
        LeaveBalance balance = balanceRepository.findForUpdate(employee.getId(), type.getId(), p.balanceYear())
                .orElseGet(() -> balanceRepository.saveAndFlush(new LeaveBalance(employee, type, p.balanceYear(), BigDecimal.ZERO)));
        if (balance.getCreditedDays().signum() > 0) {
            throw new BusinessRuleViolationException("LEAVE_CARD_BALANCE_ALREADY_PROVISIONED: " + p.leaveCode() + " " + p.balanceYear() + " already carries a credit that is not an authoritative posting");
        }
        BigDecimal pre = balance.getPermanentBalance();
        balance.setCreditedDays(credit);
        LeaveLedgerSource source = "INITIAL_JOINING_CREDIT".equals(p.eventType()) ? LeaveLedgerSource.INITIAL_JOINING_CREDIT : LeaveLedgerSource.LEAVE_CARD_ANNUAL_CREDIT;
        LeaveLedgerEntry entry = new LeaveLedgerEntry(employee, type, p.effectiveDate(), credit, description, source);
        entry.setTransactionCategory(source.name());
        entry.setPreBalance(pre);
        entry.setPostBalance(balance.getPermanentBalance());
        entry.setPreBuffer(BigDecimal.ZERO);
        entry.setPostBuffer(BigDecimal.ZERO);
        return ledgerRepository.saveAndFlush(entry);
    }

    /**
     * The EL/HPL projection row of a calendar year. A row for the previous year that is UNIFIED_ACTIVE is rolled forward (permanent balance and buffer become the opening of the new row,
     * with a zero-delta BALANCE_YEAR_CARRY_FORWARD marker keeping the provenance); an employee with no prior row starts a fresh UNIFIED_ACTIVE row (live onboarding); a prior row that is
     * LEGACY / RECONCILIATION_REQUIRED is NEVER rolled forward - the take-on exercise owns it.
     */
    LeaveBalance ensureStatutoryRow(Employee employee, LeaveType type, int year) {
        lock(LOCK_YEAR_ROW, employee.getId(), type.getId(), String.valueOf(year));
        Optional<LeaveBalance> existing = balanceRepository.findForUpdate(employee.getId(), type.getId(), year);
        if (existing.isPresent()) {
            return existing.get();
        }
        Optional<LeaveBalance> prior = balanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(employee.getId(), type.getId(), year - 1);
        if (prior.isPresent() && prior.get().getAuthorityState() != LeaveAuthorityState.UNIFIED_ACTIVE) {
            throw new BusinessRuleViolationException("STATUTORY_LEAVE_RECONCILIATION_REQUIRED: " + type.getCode() + " " + (year - 1) + " is not yet a verified unified balance");
        }
        LeaveBalance fresh = new LeaveBalance(employee, type, year, BigDecimal.ZERO);
        fresh.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
        if (prior.isPresent()) {
            fresh.setCreditedDays(prior.get().getPermanentBalance());
            fresh.setBufferDays(prior.get().getBufferDays());
        }
        LeaveBalance saved = balanceRepository.saveAndFlush(fresh);
        if (prior.isPresent()) {
            BigDecimal carried = saved.getPermanentBalance().add(saved.getBufferDays());
            LeaveLedgerEntry marker = new LeaveLedgerEntry(employee, type, LocalDate.of(year, 1, 1), BigDecimal.ZERO,
                    "Balance carried forward from " + (year - 1) + " into " + year + ": permanent " + saved.getPermanentBalance() + ", buffer " + saved.getBufferDays(), LeaveLedgerSource.BALANCE_YEAR_CARRY_FORWARD);
            marker.setTransactionCategory(LeaveLedgerSource.BALANCE_YEAR_CARRY_FORWARD.name());
            marker.setPreBalance(carried);
            marker.setPostBalance(carried);
            marker.setPreBuffer(saved.getBufferDays());
            marker.setPostBuffer(saved.getBufferDays());
            ledgerRepository.saveAndFlush(marker);
        }
        return saved;
    }

    /** The accrual run row must be COMMITTED before any per-employee posting (its ledger entries reference it), so it is created in its own transaction. Idempotent. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long ensureRun(Long leaveTypeId, int year, int half, LocalDate effectiveDate, Long initiatedBy) {
        jdbc.update("INSERT INTO statutory_leave_accrual_runs(leave_type_id, cycle_year, half_year, effective_date, initiated_by_employee_id) VALUES (?,?,?,?,?) ON CONFLICT (leave_type_id, cycle_year, half_year) DO NOTHING",
                leaveTypeId, year, half, java.sql.Date.valueOf(effectiveDate), initiatedBy);
        jdbc.update("UPDATE statutory_leave_accrual_runs SET status = 'RUNNING' WHERE leave_type_id = ? AND cycle_year = ? AND half_year = ?", leaveTypeId, year, half);
        return jdbc.queryForObject("SELECT id FROM statutory_leave_accrual_runs WHERE leave_type_id = ? AND cycle_year = ? AND half_year = ?", Long.class, leaveTypeId, year, half);
    }

    /** Pre-provisions the year row of a UNIFIED_ACTIVE balance (called by the January cycle before crediting). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void provisionYearRow(Long employeeId, Long leaveTypeId, int year) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow(() -> new BusinessRuleViolationException("Employee not found"));
        LeaveType type = typeRepository.findById(leaveTypeId).orElseThrow(() -> new BusinessRuleViolationException("Leave type not found"));
        ensureStatutoryRow(employee, type, year);
    }

    private void lock(int namespace, Object... parts) {
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", rs -> { }, namespace, Objects.hash(parts));
    }

    private static String describe(Posting p, BigDecimal credit) {
        String text = p.eventType() + " " + p.leaveCode() + " " + p.periodKey() + ": " + credit + " day(s); basis " + (p.dateOfJoining() == null ? "cycle " + p.effectiveDate() : "DOJ " + p.dateOfJoining())
                + "; initiated " + p.triggerDate() + "; " + p.calculation();
        return text.length() <= 255 ? text : text.substring(0, 252) + "...";
    }
}
