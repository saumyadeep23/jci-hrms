package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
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
 * P3 real two-transaction races (two threads, two connections, one barrier): physical EL vs in-service encashment and
 * encashment vs encashment against ONE unified EL pool; duplicate arrear generation and approval retry against the DB
 * uniqueness identity. The statutory ledger is immutable, so fixture rows (uniquely named) are not cleaned up.
 */
@SpringBootTest
class LeaveEncashmentP3ConcurrencyIT {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 700_000));
    private static final int YEAR = 2027;

    @Autowired StatutoryLeaveLedgerService statutory; @Autowired LeaveFinancialRevisionService revisionService;
    @Autowired SupplementaryDisbursementService supplementary; @Autowired PayrollRunRepository payrollRuns;
    @Autowired LeaveBalanceRepository balances; @Autowired LeaveTypeRepository leaveTypes; @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations; @Autowired GradeScaleMasterRepository scales;
    @Autowired RegularPayFixationRepository fixations; @Autowired DaRateHistoryRepository daRates; @Autowired LeaveEncashmentApplicationRepository encashments;
    @Autowired PlatformTransactionManager txm; @Autowired JdbcTemplate jdbc;

    TransactionTemplate tx; int seq; Employee payee, maker, verifier, approver; LeaveType el;

    @BeforeEach void setUp() {
        tx = new TransactionTemplate(txm); seq = SEQ.incrementAndGet();
        el = leaveTypes.findByCode("EL").orElseThrow();
        Department d = departments.save(new Department("P3C" + seq, "P3 Concurrency Dept " + seq));
        Designation g = designations.save(new Designation("P3 Concurrency Officer " + seq));
        payee = emp("P3P", "Payee", d, g); maker = emp("P3M", "Maker", d, g); verifier = emp("P3V", "Verifier", d, g); approver = emp("P3A", "Approver", d, g);
    }
    private Employee emp(String prefix, String last, Department d, Designation g) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Race", last, prefix.toLowerCase() + seq + "@example.com", LocalDate.of(2015, 1, 1), d, g);
        e.setCpfAcNo(prefix + seq);
        e.setPanNumber("ZR" + prefix.charAt(2) + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26) + String.format("%04d", (seq / 676) % 10_000) + "Z");
        return employees.save(e);
    }
    private void openEl(String days) {
        tx.executeWithoutResult(s -> {
            LeaveBalance b = new LeaveBalance(payee, el, YEAR, BigDecimal.ZERO); b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
            b = balances.saveAndFlush(b);
            statutory.credit(b, new BigDecimal(days), BigDecimal.ZERO, LocalDate.of(YEAR, 1, 1), LeaveLedgerSource.EL_SEMI_ANNUAL_ACCRUAL, null, "P3 test opening EL");
        });
    }
    private void physical(String days, long hold) {
        tx.executeWithoutResult(s -> { statutory.reserve(new LeaveApplication(payee, el, LocalDate.of(YEAR, 3, 1), LocalDate.of(YEAR, 3, 20), new BigDecimal(days), "p3"), el, new BigDecimal(days)); sleep(hold); });
    }
    private void encash(String days, long hold) {
        tx.executeWithoutResult(s -> { statutory.reserveEncashment(new LeaveEncashmentApplication(payee, EncashmentType.IN_SERVICE_EL, new BigDecimal(days), BigDecimal.ZERO), el, YEAR, new BigDecimal(days)); sleep(hold); });
    }

    private record Outcome(Throwable error, long millis) {}
    private List<Outcome> race(Runnable a, Runnable b) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2); ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Outcome>> fs = new ArrayList<>();
            for (Runnable r : List.of(a, b)) fs.add(pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS); long t0 = System.nanoTime(); Throwable err = null;
                try { r.run(); } catch (Throwable t) { err = t; }
                return new Outcome(err, (System.nanoTime() - t0) / 1_000_000);
            }));
            List<Outcome> out = new ArrayList<>(); for (Future<Outcome> f : fs) out.add(f.get(60, TimeUnit.SECONDS)); return out;
        } finally { pool.shutdownNow(); }
    }
    private void assertOnePoolWinner(List<Outcome> o) {
        assertThat(o.stream().filter(x -> x.error() == null).count()).as("exactly one of the two 15-day claims on a 20-day pool succeeds").isEqualTo(1);
        Outcome loser = o.stream().filter(x -> x.error() != null).findFirst().orElseThrow();
        assertThat(loser.error()).isInstanceOf(InsufficientLeaveBalanceException.class);
        assertThat(loser.millis()).as("loser genuinely blocked on the winner's row lock").isGreaterThanOrEqualTo(300);
        BigDecimal[] p = jdbc.queryForObject("select credited_days - used_days + buffer_days, reserved_days + reserved_buffer_days from leave_balances where employee_id=? and leave_type_id=? and year=?",
                (rs, i) -> new BigDecimal[]{rs.getBigDecimal(1), rs.getBigDecimal(2)}, payee.getId(), el.getId(), YEAR);
        assertThat(p[1]).as("reserved once").isEqualByComparingTo("15"); assertThat(p[0]).isEqualByComparingTo("20");
        assertThat(p[0].subtract(p[1])).as("no negative EL").isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(jdbc.queryForObject("select coalesce(sum(delta_days),0) from leave_ledger_entries where employee_id=? and leave_type_id=?", BigDecimal.class, payee.getId(), el.getId())).as("projection == ledger").isEqualByComparingTo(p[0]);
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", Integer.class, payee.getId())).as("no debit at reservation").isZero();
    }

    @Test void physicalElVsInServiceEncashment_onlyOneConsumesTheSamePool() throws Exception {
        openEl("20"); assertOnePoolWinner(race(() -> physical("15", 500), () -> encash("15", 500)));
    }
    @Test void encashmentVsEncashment_onlyOneConsumesTheSamePool() throws Exception {
        openEl("20"); assertOnePoolWinner(race(() -> encash("15", 500), () -> encash("15", 500)));
    }

    // ---- arrear: duplicate generation, approval retry, no leave effect, retired payee -------------------------

    private Long approvedEncashmentWithPay(LocalDate original) {
        GradeScaleMaster scale = scales.findAll().stream().filter(s -> s.getScaleType() == ScaleType.IDA).findFirst().orElseThrow();   // reuse an existing IDA scale (hierarchy_level is unique)
        fixations.saveAndFlush(new RegularPayFixation(payee, scale, new BigDecimal("60000.00"), original.minusYears(1)));
        daRates.saveAndFlush(new DaRateHistory(ScaleType.IDA, original.withDayOfYear(1), new BigDecimal("12.00"), true));   // the retrospective revision
        LeaveEncashmentApplication a = new LeaveEncashmentApplication(payee, EncashmentType.IN_SERVICE_EL, new BigDecimal("15.00"), BigDecimal.ZERO);
        a.setHrApprovalStatus(ApprovalStatus.APPROVED); a.setFinanceApprovalStatus(ApprovalStatus.APPROVED);
        a.setDaRateApplied(new BigDecimal("10.00")); a.setGrossAmount(new BigDecimal("33000.00"));
        a.freezePaySnapshot(new BigDecimal("60000.00"), new BigDecimal("6000.00"), 30, LeaveFinancialRevisionService.FORMULA_VERSION, original);
        return encashments.saveAndFlush(a).getId();
    }

    @Test void duplicateArrearGenerationAndApprovalRetry_converge_noLeaveEffect_retiredPayeeStaysRetired() throws Exception {
        LocalDate original = LocalDate.of(2100 + seq % 800, 5, 1);
        payee.setStatus(EmployeeStatus.RETIRED); employees.saveAndFlush(payee);
        Long appId = approvedEncashmentWithPay(original);
        int ledgerBefore = jdbc.queryForObject("select count(*) from leave_ledger_entries where employee_id=?", Integer.class, payee.getId());

        List<Outcome> gen = race(() -> revisionService.calculate(LeaveFinancialRevision.IN_SERVICE_EL, appId, "DA_REVISION", "DA-ORDER-1", original.withDayOfYear(1), maker.getId(), null),
                () -> revisionService.calculate(LeaveFinancialRevision.IN_SERVICE_EL, appId, "DA_REVISION", "DA-ORDER-1", original.withDayOfYear(1), maker.getId(), null));
        assertThat(gen).allSatisfy(o -> assertThat(o.error()).isNull());
        assertThat(jdbc.queryForObject("select count(*) from leave_financial_revisions where source_id=?", Integer.class, appId)).as("one revision for one identity").isEqualTo(1);
        Long revId = jdbc.queryForObject("select id from leave_financial_revisions where source_id=?", Long.class, appId);
        assertThat(jdbc.queryForObject("select arrear_amount from leave_financial_revisions where id=?", BigDecimal.class, revId)).isEqualByComparingTo("600.00");

        revisionService.verify(revId, verifier.getId(), true);
        List<Outcome> appr = race(() -> revisionService.approve(revId, approver.getId()), () -> revisionService.approve(revId, approver.getId()));
        assertThat(appr).allSatisfy(o -> assertThat(o.error()).isNull());
        assertThat(jdbc.queryForObject("select count(*) from leave_financial_events where source_type='EL_ENCASHMENT_ARREAR' and source_id=? and status<>'REVERSED'", Integer.class, revId)).as("one payable").isEqualTo(1);
        // CONFIRMED routing: a RETIRED payee's arrear is paid by supplementary disbursement (never salary payroll), and completes to a Service Book entry once.
        Long suppId = jdbc.queryForObject("select id from supplementary_disbursements where source_type='IN_SERVICE_EL_ENCASHMENT_ARREAR' and source_id=?", Long.class, revId);
        assertThat(jdbc.queryForObject("select status from leave_financial_events where source_type='EL_ENCASHMENT_ARREAR' and source_id=?", String.class, revId)).isEqualTo("INGESTED");
        assertThat(jdbc.queryForObject("select employment_status_snapshot from supplementary_disbursements where id=?", String.class, suppId)).isEqualTo("RETIRED");
        assertThatThrownBy(() -> supplementary.authorize(suppId, approver.getId())).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        supplementary.authorize(suppId, verifier.getId());
        supplementary.markPaid(suppId, "UTR-ARR-1", LocalDate.of(2027, 2, 1), verifier.getId()); supplementary.markPaid(suppId, "UTR-ARR-1", LocalDate.of(2027, 2, 1), verifier.getId());
        assertThat(jdbc.queryForObject("select count(*) from employee_service_book where leave_source_type='IN_SERVICE_EL_ENCASHMENT' and leave_source_id=? and leave_revision_id=? and leave_financial_event_id is not null and leave_ledger_entry_id is null", Integer.class, appId, revId))
                .as("one supplementary Service Book entry, source/revision/event linked, no leave debit reference").isEqualTo(1);
        assertThat(jdbc.queryForObject("select event_kind from leave_financial_events where source_id=? and source_type='EL_ENCASHMENT_ARREAR'", String.class, revId)).isEqualTo("EL_ENCASHMENT_ARREAR_PAYABLE");

        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries where employee_id=?", Integer.class, payee.getId())).as("arrear posted no leave ledger row").isEqualTo(ledgerBefore);
        assertThat(jdbc.queryForObject("select count(*) from leave_balances where employee_id=?", Integer.class, payee.getId())).as("leave account not reopened").isZero();
        assertThat(jdbc.queryForObject("select status from employees where id=?", String.class, payee.getId())).as("payee not reactivated").isEqualTo("RETIRED");
    }
    private static void sleep(long ms) { if (ms > 0) try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    @Test void activeInServiceArrear_payrollIngestsOnce_finalizationCompletes_serviceBookUnique_originalElDebitUntouched() {
        LocalDate original = LocalDate.of(2100 + seq % 800, 5, 1);
        openEl("100");
        Long appId = approvedEncashmentWithPay(original);
        tx.executeWithoutResult(s -> {                                             // a REAL original in-service EL debit through the statutory ledger
            LeaveEncashmentApplication a = encashments.findById(appId).orElseThrow();
            statutory.reserveEncashment(a, el, YEAR, a.getElDaysClaimed());
            statutory.finalizeEncashment(a, el, YEAR, approver);
        });
        Long debitId = jdbc.queryForObject("select id from leave_ledger_entries where employee_id=? and source='EL_ENCASHMENT_DEBIT'", Long.class, payee.getId());
        int ledgerRows = jdbc.queryForObject("select count(*) from leave_ledger_entries where employee_id=?", Integer.class, payee.getId());

        Long revId = revisionService.calculate(LeaveFinancialRevision.IN_SERVICE_EL, appId, "DA_REVISION", "DA-ACTIVE-1", original.withDayOfYear(1), maker.getId(), null).getId();
        revisionService.verify(revId, verifier.getId(), false);                    // ACTIVE payee: no separated-payee verification needed
        revisionService.approve(revId, approver.getId());
        assertThat(jdbc.queryForObject("select count(*) from supplementary_disbursements where source_id=? and source_type='IN_SERVICE_EL_ENCASHMENT_ARREAR'", Integer.class, revId)).as("ACTIVE payee is not routed to supplementary").isZero();
        assertThat(jdbc.queryForObject("select status from leave_financial_events where source_type='EL_ENCASHMENT_ARREAR' and source_id=?", String.class, revId)).isEqualTo("PENDING");

        PayrollRun run = payrollRuns.saveAndFlush(new PayrollRun(2300 + seq % 600, 1 + seq % 12, LocalDate.of(2300, 1, 1), LocalDate.of(2300, 1, 31)));
        tx.executeWithoutResult(s -> {                                             // what PayrollRunService.compute does, inside one transaction
            var mine = revisionService.pendingArrearEventsByEmployee().get(payee.getId());
            assertThat(mine).as("payroll queue holds the approved arrear event").hasSize(1);
            assertThat(revisionService.payrollHeadCode(mine.get(0))).isEqualTo("EL_ENCASHMENT_ARREAR");
            revisionService.ingest(mine.get(0), run); revisionService.ingest(mine.get(0), run);
        });
        assertThat(jdbc.queryForObject("select status from leave_financial_events where source_type='EL_ENCASHMENT_ARREAR' and source_id=?", String.class, revId)).isEqualTo("INGESTED");
        assertThat(revisionService.pendingArrearEventsByEmployee().get(payee.getId())).as("a retried compute finds nothing to ingest again").isNull();
        assertThat(jdbc.queryForObject("select payroll_run_id from leave_financial_events where source_type='EL_ENCASHMENT_ARREAR' and source_id=?", Long.class, revId)).isEqualTo(run.getId());

        tx.executeWithoutResult(s -> { revisionService.onRunFinalized(run); revisionService.onRunFinalized(run); });   // finalisation callback + retry
        assertThat(jdbc.queryForObject("select status from leave_financial_events where source_type='EL_ENCASHMENT_ARREAR' and source_id=?", String.class, revId)).isEqualTo("DISBURSED");
        assertThat(jdbc.queryForObject("select status from leave_financial_revisions where id=?", String.class, revId)).isEqualTo("DISBURSED");
        assertThat(jdbc.queryForObject("select count(*) from employee_service_book where leave_source_type='IN_SERVICE_EL_ENCASHMENT' and leave_source_id=? and leave_revision_id=? and leave_financial_event_id is not null and leave_ledger_entry_id is null", Integer.class, appId, revId))
                .as("Service Book supplementary entry is unique and source-linked").isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries where employee_id=?", Integer.class, payee.getId())).as("arrear created no EL debit").isEqualTo(ledgerRows);
        assertThat(jdbc.queryForObject("select delta_days from leave_ledger_entries where id=?", BigDecimal.class, debitId)).as("original EL debit unchanged").isEqualByComparingTo("-15");
    }
}
