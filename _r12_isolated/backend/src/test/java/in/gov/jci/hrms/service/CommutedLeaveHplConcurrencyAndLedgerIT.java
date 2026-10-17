package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P2 acceptance: genuine two-transaction (two threads, two connections) Commuted/HPL races against the
 * pessimistic-locked HPL projection, plus exact projection == ledger reconciliation for Commuted sanction and
 * post-sanction reversal. Not class-level @Transactional: fixtures are committed so worker threads see them.
 * The posted ledger is immutable (DB triggers), so fixture rows (uniquely named employees) cannot be cleaned up.
 */
@SpringBootTest
class CommutedLeaveHplConcurrencyAndLedgerIT {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 1_000_000));
    private static final int YEAR = 2027;
    private final AtomicInteger NEXT_SLOT = new AtomicInteger(); // distinct, non-overlapping date range per application (DB exclusion constraint)

    @Autowired StatutoryLeaveLedgerService statutory;
    @Autowired LeaveApplicationService leaveService;
    @Autowired LeaveLinkOfficerService linkOfficers;
    @Autowired LeaveApplicationRepository applications;
    @Autowired LeaveBalanceRepository balances;
    @Autowired LeaveTypeRepository leaveTypes;
    @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments;
    @Autowired DesignationRepository designations;
    @Autowired PlatformTransactionManager txm;
    @Autowired JdbcTemplate jdbc;

    TransactionTemplate tx;
    Employee employee, approver;
    LeaveType hpl, commuted;
    int seq;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(txm);
        seq = SEQ.incrementAndGet();
        hpl = leaveTypes.findByCode("HPL").orElseThrow();
        commuted = leaveTypes.findByCode("COMMUTED").orElseThrow();
        Department d = departments.save(new Department("P2C" + seq, "P2 Concurrency Dept " + seq));
        Designation g = designations.save(new Designation("P2 Concurrency Officer " + seq));
        employee = newEmployee("P2C", "Tester", d, g);
        approver = newEmployee("P2A", "Approver", d, g);
    }

    private Employee newEmployee(String prefix, String last, Department d, Designation g) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Race", last, prefix.toLowerCase() + seq + "@example.com", LocalDate.of(2020, 1, 1), d, g);
        e.setCpfAcNo(prefix + seq);
        // the convenience constructor hardcodes PAN/CPF a/c no, both uniquely constrained among active employees
        e.setPanNumber("ZQ" + prefix.charAt(2) + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26)
                + String.format("%04d", (seq / 676) % 10_000) + "Z");
        return employees.save(e);
    }

    // ---- fixtures -------------------------------------------------------------------------------------------

    /** UNIFIED_ACTIVE HPL projection whose opening is posted through the ledger service (opening ledger row = +opening). */
    private void openHpl(String opening) {
        tx.executeWithoutResult(s -> {
            LeaveBalance b = new LeaveBalance(employee, hpl, YEAR, BigDecimal.ZERO);
            b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
            b = balances.saveAndFlush(b);
            statutory.credit(b, new BigDecimal(opening), BigDecimal.ZERO, LocalDate.of(YEAR, 1, 1),
                    LeaveLedgerSource.HPL_SEMI_ANNUAL_ACCRUAL, null, "P2 test opening HPL");
        });
    }

    private Long newApplication(LeaveType type, String days) {
        return tx.execute(s -> {
            LocalDate start = LocalDate.of(YEAR, 3, 1).plusDays(30L * NEXT_SLOT.getAndIncrement());
            LeaveApplication a = new LeaveApplication(employee, type, start, start.plusDays(9), new BigDecimal(days), "p2 test");
            a.setStatus(LeaveApplicationStatus.PENDING_APPROVAL);
            a.setWorkflowStage(LeaveWorkflowStage.BALANCE_HELD);
            a.setCurrentAssignedTo(approver);
            return applications.saveAndFlush(a).getId();
        });
    }

    /** Exactly what LeaveApplicationService.submit() calls on the ledger boundary: reserve(app, HPL, amount). */
    private void reserve(Long appId, BigDecimal hplAmount, long holdMillis) {
        tx.executeWithoutResult(s -> {
            LeaveApplication a = applications.findForUpdate(appId).orElseThrow();
            statutory.reserve(a, hpl, hplAmount);
            sleep(holdMillis); // keep the row lock held so the competing transaction genuinely blocks on FOR UPDATE
        });
    }

    // ---- readers --------------------------------------------------------------------------------------------

    private BigDecimal[] projection() { // [permanent balance (credited-used+buffer), reserved]
        return jdbc.queryForObject("select credited_days - used_days + buffer_days, reserved_days + reserved_buffer_days from leave_balances where employee_id=? and leave_type_id=? and year=?",
                (rs, i) -> new BigDecimal[]{rs.getBigDecimal(1), rs.getBigDecimal(2)}, employee.getId(), hpl.getId(), YEAR);
    }
    private BigDecimal ledgerDerived() {
        return jdbc.queryForObject("select coalesce(sum(delta_days),0) from leave_ledger_entries where employee_id=? and leave_type_id=?", BigDecimal.class, employee.getId(), hpl.getId());
    }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }
    private int ledgerRows(String cond) { return count("select count(*) from leave_ledger_entries where employee_id=? and " + cond, employee.getId()); }

    private void assertCommonInvariants() {
        BigDecimal[] p = projection();
        assertThat(p[0]).as("no negative HPL").isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(p[1]).as("no negative reservation").isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(p[0]).as("projection == ledger").isEqualByComparingTo(ledgerDerived());
        assertThat(count("select count(*) from leave_balances where employee_id=? and leave_type_id=?", employee.getId(), commuted.getId()))
                .as("no independent Commuted balance").isZero();
        assertThat(count("select count(*) from (select related_leave_application_id from leave_ledger_entries where employee_id=? and delta_days<0 and related_leave_application_id is not null group by 1 having count(*)>1) x", employee.getId()))
                .as("no duplicate debit per application").isZero();
        assertThat(count("select count(*) from (select reversal_of_entry_id from leave_ledger_entries where employee_id=? and reversal_of_entry_id is not null group by 1 having count(*)>1) x", employee.getId()))
                .as("no duplicate reversal").isZero();
    }

    // ---- A. real concurrency --------------------------------------------------------------------------------

    private record Outcome(Throwable error, long millis) {}

    /** Runs both actions on two threads/transactions released by one barrier; returns per-action outcome. */
    private List<Outcome> race(Runnable a, Runnable b) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Outcome>> fs = new ArrayList<>();
            for (Runnable r : List.of(a, b)) {
                fs.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    long t0 = System.nanoTime();
                    Throwable err = null;
                    try { r.run(); } catch (Throwable t) { err = t; }
                    return new Outcome(err, (System.nanoTime() - t0) / 1_000_000);
                }));
            }
            List<Outcome> out = new ArrayList<>();
            for (Future<Outcome> f : fs) out.add(f.get(60, TimeUnit.SECONDS));
            return out;
        } finally { pool.shutdownNow(); }
    }

    private void assertExactlyOneWinner(List<Outcome> o, Long appA, Long appB) {
        long ok = o.stream().filter(x -> x.error() == null).count();
        assertThat(ok).as("exactly one reservation succeeds").isEqualTo(1);
        Outcome loser = o.stream().filter(x -> x.error() != null).findFirst().orElseThrow();
        assertThat(loser.error()).as("controlled insufficient-balance result").isInstanceOf(InsufficientLeaveBalanceException.class);
        assertThat(loser.millis()).as("loser genuinely blocked on the winner's row lock").isGreaterThanOrEqualTo(300);
        // opening 10, one reservation of 6 -> reserved 6, available 4, no debit ledger yet, projection == ledger == 10
        assertThat(projection()[1]).isEqualByComparingTo("6");
        assertThat(projection()[0]).isEqualByComparingTo("10");
        assertThat(ledgerDerived()).isEqualByComparingTo("10");
        assertThat(ledgerRows("delta_days<0")).as("reservation posts no ledger debit").isZero();
        int reservedApps = count("select count(*) from leave_applications where id in (?,?) and coalesce(debited_permanent_days,0)+coalesce(debited_buffer_days,0)=6", appA, appB);
        assertThat(reservedApps).as("exactly one application carries the reservation allocation").isEqualTo(1);
        assertCommonInvariants();
    }

    @Test
    void commutedVsCommuted_realConcurrency_onlyOneReservesSixHpl() throws Exception {
        openHpl("10");
        Long c1 = newApplication(commuted, "3.0"), c2 = newApplication(commuted, "3.0"); // 3 x 2 = 6 HPL each
        BigDecimal six = new BigDecimal("3.0").multiply(BigDecimal.valueOf(2));
        assertExactlyOneWinner(race(() -> reserve(c1, six, 500), () -> reserve(c2, six, 500)), c1, c2);
    }

    @Test
    void commutedVsOrdinaryHpl_realConcurrency_onlyOneSucceeds() throws Exception {
        openHpl("10");
        Long c = newApplication(commuted, "3.0"), h = newApplication(hpl, "6.0");
        assertExactlyOneWinner(race(() -> reserve(c, new BigDecimal("6.0"), 500), () -> reserve(h, new BigDecimal("6.0"), 500)), c, h);
    }

    // ---- B. projection == ledger through the real sanction / cancel service path ----------------------------

    @Test
    void commutedSanctionThenReversal_projectionEqualsLedger() {
        openHpl("20");
        assertThat(projection()[0]).isEqualByComparingTo("20");
        assertThat(ledgerDerived()).isEqualByComparingTo("20");

        Long id = newApplication(commuted, "5.0"); // 5 x 2 = 10 HPL
        reserve(id, new BigDecimal("10.0"), 0);
        assertThat(projection()[1]).isEqualByComparingTo("10");

        // sanction via the real service (Commuted debits HPL)
        // a Commuted Leave of more than 3 days needs an explicitly selected Link Officer (work-continuity cover) before sanction - the confirmed rule
        linkOfficers.select(id, employees.save(newEmployee("P2L", "LinkCover", employee.getDepartment(), employee.getDesignation())).getId(), "cover", false, approver.getId());
        leaveService.approve(id);
        assertThat(projection()[0]).as("projection after sanction").isEqualByComparingTo("10");
        assertThat(projection()[1]).as("reservation consumed").isEqualByComparingTo("0");
        assertThat(ledgerDerived()).as("ledger-derived after sanction").isEqualByComparingTo("10");
        assertThat(jdbc.queryForList("select delta_days, source from leave_ledger_entries where employee_id=? and delta_days<0", employee.getId()))
                .hasSize(1).first().satisfies(r -> {
                    assertThat((BigDecimal) r.get("delta_days")).isEqualByComparingTo("-10");
                    assertThat(r.get("source")).isEqualTo("COMMUTED_LEAVE_HPL_DEBIT");
                });
        assertCommonInvariants();
        // Gate C: COMMUTED_HPL_SERVICE_BOOK = NOT_REQUIRED (accepted rule set: only EOL / LND / Educational / Sabbatical are Service Book events); the HPL debit above IS the authoritative record
        assertThat(count("select count(*) from employee_service_book where employee_id=?", employee.getId())).as("no Service Book entry for a sanctioned Commuted Leave").isZero();
        Long debitId = jdbc.queryForObject("select id from leave_ledger_entries where employee_id=? and delta_days<0", Long.class, employee.getId());
        BigDecimal debitBefore = jdbc.queryForObject("select delta_days from leave_ledger_entries where id=?", BigDecimal.class, debitId);

        // post-sanction reversal via the real cancel path
        leaveService.cancel(id);
        assertThat(projection()[0]).as("projection after reversal").isEqualByComparingTo("20");
        assertThat(ledgerDerived()).as("ledger-derived after reversal (20 -10 +10)").isEqualByComparingTo("20");
        assertThat(jdbc.queryForObject("select delta_days from leave_ledger_entries where id=?", BigDecimal.class, debitId))
                .as("original debit immutable").isEqualByComparingTo(debitBefore);
        assertThat(jdbc.queryForList("select delta_days, source, reversal_of_entry_id from leave_ledger_entries where employee_id=? and reversal_of_entry_id is not null", employee.getId()))
                .hasSize(1).first().satisfies(r -> {
                    assertThat((BigDecimal) r.get("delta_days")).isEqualByComparingTo("10");
                    assertThat(r.get("source")).isEqualTo("COMMUTED_LEAVE_HPL_REVERSAL");
                    assertThat(((Number) r.get("reversal_of_entry_id")).longValue()).isEqualTo(debitId);
                });
        assertThat(ledgerRows("delta_days<>0")).as("opening + debit + reversal only").isEqualTo(3);

        // retries must not create another +10
        assertThatThrownBy(() -> leaveService.cancel(id)).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(s ->
                statutory.reverseSanction(applications.findForUpdate(id).orElseThrow(), hpl, employee))).isInstanceOf(RuntimeException.class);
        assertThat(ledgerRows("reversal_of_entry_id is not null")).as("exactly one reversal").isEqualTo(1);
        assertThat(projection()[0]).isEqualByComparingTo("20");
        assertThat(ledgerDerived()).isEqualByComparingTo("20");
        assertCommonInvariants();
        assertThat(count("select count(*) from employee_service_book where employee_id=?", employee.getId())).as("nor for its cancellation / reversal: the ledger reversal above is the correction record").isZero();
    }

    private static void sleep(long ms) { if (ms > 0) try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
