package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import in.gov.jci.hrms.exception.TerminalLeaveBalanceChangedException;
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
 * P4 against the real database (two threads/two connections where balance competition is involved): terminal settlement vs physical EL,
 * vs in-service encashment, duplicate approval, stale snapshot / stale verification, atomic rollback, distinct terminal ledger sources,
 * idempotent disbursement, linked reversal, and terminal arrears after retirement (no leave effect, cumulative, idempotent).
 * The statutory ledger is immutable, so uniquely named fixtures are left behind.
 */
@SpringBootTest
class TerminalLeaveP4IT {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 600_000));
    private static final int YEAR = 2027;
    private static final LocalDate SEPARATION = LocalDate.of(YEAR, 6, 30);

    @Autowired TerminalSettlementService terminal; @Autowired TerminalLeaveVerificationService verification; @Autowired StatutoryLeaveLedgerService statutory;
    @Autowired LeaveFinancialRevisionService revisions; @Autowired TerminalEncashmentRevisionSource terminalSource;
    @Autowired SupplementaryDisbursementService supplementary; @Autowired GradeScaleMasterRepository scaleRepo; @Autowired EmployeeBankAccountRepository bankAccounts;
    @Autowired TerminalSettlementRepository settlements; @Autowired TerminalSettlementBeneficiaryRepository beneficiaries;
    @Autowired LeaveBalanceRepository balances; @Autowired LeaveTypeRepository leaveTypes; @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations; @Autowired GradeScaleMasterRepository scales;
    @Autowired RegularPayFixationRepository fixations; @Autowired DaRateHistoryRepository daRates;
    @Autowired PlatformTransactionManager txm; @Autowired JdbcTemplate jdbc;

    TransactionTemplate tx; int seq; Employee subject, preparer, verifier, approver; LeaveType el, hpl;

    @BeforeEach void setUp() {
        tx = new TransactionTemplate(txm); seq = SEQ.incrementAndGet();
        el = leaveTypes.findByCode("EL").orElseThrow(); hpl = leaveTypes.findByCode("HPL").orElseThrow();
        Department d = departments.save(new Department("P4C" + seq, "P4 Dept " + seq));
        Designation g = designations.save(new Designation("P4 Officer " + seq));
        subject = emp("P4S", "Subject", d, g); preparer = emp("P4P", "Preparer", d, g); verifier = emp("P4V", "Verifier", d, g); approver = emp("P4A", "Approver", d, g);
    }
    private Employee emp(String prefix, String last, Department d, Designation g) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Term", last, prefix.toLowerCase() + seq + "@example.com", LocalDate.of(2000, 1, 1), d, g);
        e.setCpfAcNo(prefix + seq);
        e.setPanNumber("ZS" + prefix.charAt(2) + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26) + String.format("%04d", (seq / 676) % 10_000) + "Z");
        return employees.save(e);
    }
    private void open(LeaveType type, String days) {
        tx.executeWithoutResult(s -> {
            LeaveBalance b = new LeaveBalance(subject, type, YEAR, BigDecimal.ZERO); b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
            b = balances.saveAndFlush(b);
            statutory.credit(b, new BigDecimal(days), BigDecimal.ZERO, LocalDate.of(YEAR, 1, 1), type == el ? LeaveLedgerSource.EL_SEMI_ANNUAL_ACCRUAL : LeaveLedgerSource.HPL_SEMI_ANNUAL_ACCRUAL, null, "P4 test opening");
        });
    }
    /** A frozen DRAFT candidate exactly as generate() would leave it (boundary read first), with a valid beneficiary allocation. */
    private Long candidate(String elDays, String hplDays) {
        TerminalLeaveVerificationService.Boundary b = verification.currentBoundary(subject.getId(), YEAR);
        BigDecimal elD = new BigDecimal(elDays), hplD = new BigDecimal(hplDays), basic = new BigDecimal("60000.00"), da = new BigDecimal("10.00");
        BigDecimal total = terminalSource.entitlement(basic, da, elD, hplD);
        return tx.execute(s -> {
            TerminalSettlement t = new TerminalSettlement(subject, null, SeparationType.SUPERANNUATION, SEPARATION, basic, da, new BigDecimal("6000.00"), 30, 0, elD, hplD, elD, hplD,
                    total, BigDecimal.ZERO, total, BigDecimal.ZERO, false, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, total, BigDecimal.ZERO, total);
            t.recordPreparation(preparer, b.ledgerEntryId(), b.elVersion(), b.hplVersion());
            t = settlements.saveAndFlush(t);
            beneficiaries.save(new TerminalSettlementBeneficiary(t, BeneficiaryType.SELF, "Subject", "SELF", new BigDecimal("100.00"), total, "1234567890", "IFSC0000001", "Bank", "ABCDE1234F"));
            return t.getId();
        });
    }
    private BigDecimal projection(LeaveType type) {
        return jdbc.queryForObject("select credited_days - used_days + buffer_days from leave_balances where employee_id=? and leave_type_id=? and year=?", BigDecimal.class, subject.getId(), type.getId(), YEAR);
    }
    private BigDecimal reserved(LeaveType type) {
        return jdbc.queryForObject("select reserved_days + reserved_buffer_days from leave_balances where employee_id=? and leave_type_id=? and year=?", BigDecimal.class, subject.getId(), type.getId(), YEAR);
    }
    private BigDecimal ledger(LeaveType type) {
        return jdbc.queryForObject("select coalesce(sum(delta_days),0) from leave_ledger_entries where employee_id=? and leave_type_id=?", BigDecimal.class, subject.getId(), type.getId());
    }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }
    private String certStatus(Long settlementId) { return jdbc.queryForObject("select status from terminal_leave_verification_certificates where settlement_id=? order by id desc limit 1", String.class, settlementId); }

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
            List<Outcome> out = new ArrayList<>(); for (Future<Outcome> f : fs) out.add(f.get(90, TimeUnit.SECONDS)); return out;
        } finally { pool.shutdownNow(); }
    }
    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    // ---- happy path: EL first, HPL fills the shortfall, aggregate 300, distinct sources, trace, idempotent disbursement, linked reversal ----

    @Test void approvalPostsDistinctTerminalElAndHplDebits_traceable_disbursementIdempotent_reversalLinked() {
        open(el, "250"); open(hpl, "80");
        Long id = candidate("250", "50");                                      // EL first (250), HPL fills the shortfall to the 300 ceiling (50 of 80)
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", subject.getId())).as("candidate creation debits nothing").isZero();
        verification.verify(id, verifier.getId(), "leave account checked");
        terminal.approve(id, approver.getId());

        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_EL_ENCASHMENT' and delta_days=-250", subject.getId())).isEqualTo(1);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_HPL_ENCASHMENT' and delta_days=-50", subject.getId())).isEqualTo(1);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source in ('HPL_AVAILMENT_DEBIT','EL_AVAILMENT_DEBIT','EL_ENCASHMENT_DEBIT','TERMINAL_ENCASHMENT')", subject.getId())).as("no ordinary/in-service source reused").isZero();
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and sanction_reference=?", subject.getId(), "TERMINAL-" + id)).as("both effects linked to the same settlement").isEqualTo(2);
        assertThat(projection(el)).isEqualByComparingTo(ledger(el)); assertThat(projection(hpl)).isEqualByComparingTo(ledger(hpl));
        assertThat(projection(el)).isZero(); assertThat(projection(hpl)).isEqualByComparingTo("30");
        assertThat(certStatus(id)).isEqualTo("CONSUMED");
        assertThat(jdbc.queryForObject("select status from terminal_settlements where id=?", String.class, id)).isEqualTo("APPROVED");
        assertThat(count("select count(*) from leave_financial_events where source_type='TERMINAL_SETTLEMENT' and source_id=? and event_kind='TERMINAL_SETTLEMENT_PAYABLE'", id)).as("one payable identity").isEqualTo(1);
        assertThat(count("select count(*) from employee_service_book where leave_source_type='TERMINAL_LEAVE_ENCASHMENT' and leave_source_id=? and leave_revision_id is null and leave_ledger_entry_id is not null and leave_financial_event_id is not null", id)).as("Service Book trace").isEqualTo(1);
        assertThatThrownBy(() -> terminal.approve(id, approver.getId())).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("TERMINAL_SETTLEMENT_ALREADY_APPROVED");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", subject.getId())).as("no duplicate debit").isEqualTo(2);

        assertThatThrownBy(() -> terminal.disburse(id, "NEFT-1", approver.getId())).hasMessageContaining("SUPPLEMENTARY_DISBURSEMENT_NOT_PAID");
        Long suppId = jdbc.queryForObject("select id from supplementary_disbursements where source_type='TERMINAL_LEAVE_SETTLEMENT' and source_id=?", Long.class, id);
        assertThat(count("select count(*) from supplementary_disbursements where source_type='TERMINAL_LEAVE_SETTLEMENT' and source_id=?", id)).as("terminal settlement always uses the supplementary route").isEqualTo(1);
        supplementary.authorize(suppId, verifier.getId()); supplementary.markPaid(suppId, "UTR-TS-1", LocalDate.of(2027, 7, 15), verifier.getId());
        terminal.disburse(id, "NEFT-1", approver.getId()); terminal.disburse(id, "NEFT-1", approver.getId());   // idempotent retry
        assertThatThrownBy(() -> terminal.disburse(id, "NEFT-2", approver.getId())).hasMessageContaining("TERMINAL_SETTLEMENT_ALREADY_DISBURSED");
        assertThat(jdbc.queryForObject("select status from leave_financial_events where source_type='TERMINAL_SETTLEMENT' and source_id=?", String.class, id)).isEqualTo("DISBURSED");
        assertThatThrownBy(() -> terminal.reverseApproved(id, "late", approver.getId())).hasMessageContaining("REQUIRES_FINANCIAL_RECOVERY");

        // separate settlement to exercise the linked reversal before disbursement
        open2AndReverse();
    }
    private void open2AndReverse() {
        Employee saved = subject; // fresh subject so the first settlement's balances are not reused
        Department d = departments.save(new Department("P4R" + seq, "P4 Rev Dept " + seq)); Designation g = designations.save(new Designation("P4 Rev Officer " + seq));
        seq = SEQ.incrementAndGet(); subject = emp("P4S", "Subject2", d, g);
        open(el, "100");
        Long id = candidate("100", "0"); verification.verify(id, verifier.getId(), null); terminal.approve(id, approver.getId());
        assertThat(projection(el)).isZero();
        String originalEntry = "select * from employee_service_book where leave_source_type='TERMINAL_LEAVE_ENCASHMENT' and leave_source_id=? and leave_revision_id is null";
        var originalBefore = jdbc.queryForMap(originalEntry, id);
        terminal.reverseApproved(id, "posted in error", approver.getId()); terminal.reverseApproved(id, "retry", approver.getId());
        // Gate C: the reversal is its own compensating Service Book entry, once; the original settlement entry stays exactly as it was; no money is calculated
        assertThat(jdbc.queryForMap(originalEntry, id)).as("original terminal Service Book entry untouched").isEqualTo(originalBefore);
        var reversalEntry = jdbc.queryForMap("select * from employee_service_book where leave_source_type='TERMINAL_LEAVE_ENCASHMENT_REVERSAL' and leave_source_id=?", id);   // exactly one row, or this throws
        assertThat(reversalEntry.get("event_type")).isEqualTo("EARNED_LEAVE_ENCASHABLE_REVERSED");
        assertThat(reversalEntry.get("order_number")).isEqualTo("TSE-" + id);
        assertThat(reversalEntry.get("gross_amount")).isNull(); assertThat(reversalEntry.get("days_encashed")).isNull();
        assertThat(((Number) reversalEntry.get("leave_ledger_entry_id")).longValue()).as("linked to the EL reversal ledger entry")
                .isEqualTo(jdbc.queryForObject("select id from leave_ledger_entries where employee_id=? and source='TERMINAL_EL_ENCASH_REVERSAL'", Long.class, subject.getId()));
        assertThat(reversalEntry.get("leave_financial_event_id")).as("the original payable").isEqualTo(originalBefore.get("leave_financial_event_id"));
        assertThat((String) reversalEntry.get("remarks")).contains("Terminal leave encashment TSE-" + id).contains("was reversed on").contains("posted in error").contains("Reversed by " + approver.getEmployeeCode());
        assertThat(jdbc.queryForObject("select status from supplementary_disbursements where source_type='TERMINAL_LEAVE_SETTLEMENT' and source_id=?", String.class, id)).as("unpaid supplementary reversed with the settlement").isEqualTo("REVERSED");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_EL_ENCASH_REVERSAL' and reversal_of_entry_id is not null and delta_days=100", subject.getId())).as("exactly one linked reversal").isEqualTo(1);
        assertThat(projection(el)).isEqualByComparingTo("100"); assertThat(ledger(el)).isEqualByComparingTo("100");
        assertThat(jdbc.queryForObject("select status from terminal_settlements where id=?", String.class, id)).isEqualTo("REVERSED");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_EL_ENCASHMENT' and delta_days=-100", subject.getId())).as("original debit kept").isEqualTo(1);
        subject = saved;
    }

    // ---- gates: verification required, maker-checker, stale snapshot, stale verification, atomicity ----

    @Test void verificationIsRequired_andMakerCheckerEnforced() {
        open(el, "100"); Long id = candidate("100", "0");
        assertThatThrownBy(() -> terminal.approve(id, approver.getId())).hasMessageContaining("TERMINAL_LEAVE_VERIFICATION_REQUIRED");
        assertThatThrownBy(() -> verification.verify(id, preparer.getId(), null)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThatThrownBy(() -> verification.verify(id, subject.getId(), null)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        verification.verify(id, verifier.getId(), null);
        assertThatThrownBy(() -> terminal.approve(id, preparer.getId())).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThatThrownBy(() -> terminal.approve(id, verifier.getId())).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", subject.getId())).isZero();
        assertThat(jdbc.queryForObject("select competent_verifier_rule from terminal_leave_verification_certificates where settlement_id=?", String.class, id)).isEqualTo("REQUIRES_BUSINESS_CONFIRMATION");
    }

    @Test void staleSnapshot_isDetectedAtVerification() {
        open(el, "100"); Long id = candidate("100", "0");
        physicalReserve("10", 0);                                                // statutory EL moves after the candidate was frozen
        assertThatThrownBy(() -> verification.verify(id, verifier.getId(), null)).isInstanceOf(TerminalLeaveBalanceChangedException.class);
        assertThat(count("select count(*) from terminal_leave_verification_certificates where settlement_id=?", id)).isZero();
    }

    @Test void staleVerification_isRevoked_andApprovalRefused_historyKept() {
        open(el, "100"); Long id = candidate("100", "0"); verification.verify(id, verifier.getId(), null);
        physicalReserve("10", 0);                                                // moves after verification
        assertThatThrownBy(() -> terminal.approve(id, approver.getId())).isInstanceOf(TerminalLeaveBalanceChangedException.class);
        assertThat(certStatus(id)).as("stale certificate revoked and the revocation committed").isEqualTo("REVOKED");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", subject.getId())).isZero();
        assertThat(count("select count(*) from terminal_leave_verification_certificates where settlement_id=?", id)).as("history retained").isEqualTo(1);
        assertThatThrownBy(() -> terminal.approve(id, approver.getId())).hasMessageContaining("TERMINAL_LEAVE_VERIFICATION_REQUIRED");
        assertThatThrownBy(() -> jdbc.update("delete from terminal_leave_verification_certificates where settlement_id=?", id)).hasMessageContaining("immutable");
    }

    @Test void approvalIsAtomic_noPartialElOnlySettlement() {
        open(el, "100"); // deliberately NO HPL projection row, but the candidate wants 10 HPL days
        Long id = candidate("100", "10"); verification.verify(id, verifier.getId(), null);
        assertThatThrownBy(() -> terminal.approve(id, approver.getId())).isInstanceOf(BusinessRuleViolationException.class);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", subject.getId())).as("EL debit rolled back").isZero();
        assertThat(projection(el)).isEqualByComparingTo("100");
        assertThat(certStatus(id)).isEqualTo("VERIFIED");
        assertThat(jdbc.queryForObject("select status from terminal_settlements where id=?", String.class, id)).isEqualTo("DRAFT");
        assertThat(count("select count(*) from leave_financial_events where source_type='TERMINAL_SETTLEMENT' and source_id=?", id)).isZero();
    }

    // ---- real concurrency ----------------------------------------------------------------------------------------

    private void physicalReserve(String days, long hold) {
        tx.executeWithoutResult(s -> { statutory.reserve(new LeaveApplication(subject, el, LocalDate.of(YEAR, 3, 1), LocalDate.of(YEAR, 3, 20), new BigDecimal(days), "p4"), el, new BigDecimal(days)); if (hold > 0) sleep(hold); });
    }
    private void encashReserve(String days, long hold) {
        tx.executeWithoutResult(s -> { statutory.reserveEncashment(new LeaveEncashmentApplication(subject, EncashmentType.IN_SERVICE_EL, new BigDecimal(days), BigDecimal.ZERO), el, YEAR, new BigDecimal(days)); if (hold > 0) sleep(hold); });
    }
    private void assertExactlyOneWinsOnTheSamePool(List<Outcome> o, Long settlementId, boolean terminalRunsFirstIsPossible) {
        assertThat(o.stream().filter(x -> x.error() == null).count()).as("exactly one of terminal 250 / competing 100 on a 300 pool wins").isEqualTo(1);
        Throwable loserError = o.stream().filter(x -> x.error() != null).findFirst().orElseThrow().error();
        assertThat(loserError).as("controlled domain refusal, never a 500-style failure")
                .isInstanceOfAny(InsufficientLeaveBalanceException.class, TerminalLeaveBalanceChangedException.class);
        assertThat(projection(el)).as("no negative EL").isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(projection(el)).as("projection == ledger").isEqualByComparingTo(ledger(el));
        boolean terminalWon = count("select count(*) from terminal_settlements where id=? and status='APPROVED'", settlementId) == 1;
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_EL_ENCASHMENT'", subject.getId())).as("no duplicate statutory debit").isEqualTo(terminalWon ? 1 : 0);
        assertThat(reserved(el)).isEqualByComparingTo(terminalWon ? BigDecimal.ZERO : new BigDecimal("100"));
        if (!terminalWon) assertThat(certStatus(settlementId)).as("stale verification revoked when the competing claim won").isEqualTo("REVOKED");
    }

    @Test void terminalVsPhysicalEl_realConcurrency() throws Exception {
        open(el, "300"); Long id = candidate("250", "0"); verification.verify(id, verifier.getId(), null);
        assertExactlyOneWinsOnTheSamePool(race(() -> terminal.approve(id, approver.getId()), () -> physicalReserve("100", 400)), id, true);
    }
    @Test void terminalVsInServiceEncashment_realConcurrency() throws Exception {
        open(el, "300"); Long id = candidate("250", "0"); verification.verify(id, verifier.getId(), null);
        assertExactlyOneWinsOnTheSamePool(race(() -> terminal.approve(id, approver.getId()), () -> encashReserve("100", 400)), id, true);
    }
    @Test void duplicateTerminalApproval_realConcurrency_singleDebit() throws Exception {
        open(el, "300"); Long id = candidate("250", "0"); verification.verify(id, verifier.getId(), null);
        List<Outcome> o = race(() -> terminal.approve(id, approver.getId()), () -> terminal.approve(id, approver.getId()));
        assertThat(o.stream().filter(x -> x.error() == null).count()).isEqualTo(1);
        assertThat(o.stream().filter(x -> x.error() != null).findFirst().orElseThrow().error()).hasMessageContaining("TERMINAL_SETTLEMENT_ALREADY_APPROVED");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_EL_ENCASHMENT'", subject.getId())).isEqualTo(1);
        assertThat(projection(el)).isEqualByComparingTo("50"); assertThat(projection(el)).isEqualByComparingTo(ledger(el));
        assertThat(count("select count(*) from leave_financial_events where source_type='TERMINAL_SETTLEMENT' and source_id=?", id)).as("one payable").isEqualTo(1);
    }

    // ---- terminal arrears: after retirement, cumulative, idempotent, no leave effect -------------------------------

    @Test void terminalArrears_afterRetirement_twoRevisions_noSecondLeaveDebit_idempotent() throws Exception {
        LocalDate original = LocalDate.of(2100 + seq % 800, 6, 30);
        BigDecimal basic = new BigDecimal("60000.00"), da = new BigDecimal("10.00"), elD = new BigDecimal("200"), hplD = new BigDecimal("40");
        BigDecimal originalTotal = terminalSource.entitlement(basic, da, elD, hplD);
        GradeScaleMaster scale = scales.findAll().stream().filter(x -> x.getScaleType() == ScaleType.IDA).findFirst().orElseThrow();
        fixations.saveAndFlush(new RegularPayFixation(subject, scale, basic, original.minusYears(1)));
        daRates.saveAndFlush(new DaRateHistory(ScaleType.IDA, original.withDayOfYear(1), new BigDecimal("12.00"), true));   // retrospective DA revision
        subject.setStatus(EmployeeStatus.RETIRED); employees.saveAndFlush(subject);
        Long id = tx.execute(s -> {
            TerminalSettlement t = new TerminalSettlement(subject, null, SeparationType.SUPERANNUATION, original, basic, da, new BigDecimal("6000.00"), 30, 0, elD, hplD, elD, hplD,
                    originalTotal, BigDecimal.ZERO, originalTotal, BigDecimal.ZERO, false, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, originalTotal, BigDecimal.ZERO, originalTotal);
            t.setStatus(TerminalSettlementStatus.DISBURSED);
            return settlements.saveAndFlush(t).getId();
        });
        int ledgerBefore = count("select count(*) from leave_ledger_entries where employee_id=?", subject.getId());

        List<Outcome> gen = race(() -> revisions.calculate(LeaveFinancialRevision.TERMINAL, id, "DA_REVISION", "DA-T-1", original.withDayOfYear(1), preparer.getId(), null),
                () -> revisions.calculate(LeaveFinancialRevision.TERMINAL, id, "DA_REVISION", "DA-T-1", original.withDayOfYear(1), preparer.getId(), null));
        assertThat(gen).allSatisfy(x -> assertThat(x.error()).isNull());
        assertThat(count("select count(*) from leave_financial_revisions where source_type='TERMINAL_LEAVE_ENCASHMENT' and source_id=?", id)).isEqualTo(1);
        BigDecimal expected = terminalSource.entitlement(basic, new BigDecimal("12.00"), elD, hplD).subtract(originalTotal);
        Long revId = jdbc.queryForObject("select id from leave_financial_revisions where source_id=? and source_type='TERMINAL_LEAVE_ENCASHMENT'", Long.class, id);
        assertThat(jdbc.queryForObject("select arrear_amount from leave_financial_revisions where id=?", BigDecimal.class, revId)).isEqualByComparingTo(expected);
        assertThat(jdbc.queryForObject("select frozen_hpl_days from leave_financial_revisions where id=?", BigDecimal.class, revId)).as("frozen terminal HPL days reused").isEqualByComparingTo("40");

        revisions.verify(revId, verifier.getId(), true);                       // separated payee: payment details verification is mandatory
        revisions.approve(revId, approver.getId()); revisions.approve(revId, approver.getId());
        assertThat(count("select count(*) from leave_financial_events where event_kind='TERMINAL_SETTLEMENT_ARREAR_PAYABLE' and source_id=?", revId)).as("one arrear payable").isEqualTo(1);
        Long suppId = jdbc.queryForObject("select id from supplementary_disbursements where source_type='TERMINAL_LEAVE_ARREAR' and source_id=?", Long.class, revId);
        assertThat(count("select count(*) from supplementary_disbursements where source_type='TERMINAL_LEAVE_ARREAR' and source_id=?", revId)).as("terminal arrear is paid ONLY by supplementary disbursement").isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from leave_financial_events where source_type='TERMINAL_LEAVE_ARREAR' and source_id=?", String.class, revId)).as("never queued for salary payroll").isEqualTo("INGESTED");
        assertThat(jdbc.queryForObject("select employment_status_snapshot from supplementary_disbursements where id=?", String.class, suppId)).isEqualTo("RETIRED");
        assertThatThrownBy(() -> supplementary.authorize(suppId, approver.getId())).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");     // maker (arrear approver) != authorizer
        supplementary.authorize(suppId, verifier.getId());
        supplementary.markPaid(suppId, "UTR-TARR-1", LocalDate.of(2027, 1, 15), verifier.getId()); supplementary.markPaid(suppId, "UTR-TARR-1", LocalDate.of(2027, 1, 15), verifier.getId());
        assertThat(count("select count(*) from employee_service_book where leave_source_type='TERMINAL_LEAVE_ENCASHMENT' and leave_source_id=? and leave_revision_id=? and leave_financial_event_id is not null and leave_ledger_entry_id is null", id, revId))
                .as("supplementary Service Book entry: linked to the terminal settlement, the revision and the event; no leave debit reference; not duplicated on retry").isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from leave_financial_revisions where id=?", String.class, revId)).isEqualTo("DISBURSED");
        assertThat(jdbc.queryForObject("select service_book_entry_id is not null from supplementary_disbursements where id=?", Boolean.class, suppId)).isTrue();
        assertThat(jdbc.queryForObject("select frozen_el_days from leave_financial_revisions where id=?", BigDecimal.class, revId)).as("original frozen EL days unchanged").isEqualByComparingTo("200");
        assertThat(count("select count(*) from salary_head_master where code=?", terminalSource.payrollHeadCode())).as("payroll head exists for terminal arrears").isEqualTo(1);

        assertThat(count("select count(*) from leave_ledger_entries where employee_id=?", subject.getId())).as("no second EL/HPL debit").isEqualTo(ledgerBefore);
        assertThat(count("select count(*) from leave_balances where employee_id=?", subject.getId())).as("leave account stays closed").isZero();
        assertThat(jdbc.queryForObject("select status from employees where id=?", String.class, subject.getId())).isEqualTo("RETIRED");
        assertThat(jdbc.queryForObject("select status from terminal_settlements where id=?", String.class, id)).as("original settlement untouched").isEqualTo("DISBURSED");
        assertThat(jdbc.queryForObject("select total_leave_encashment from terminal_settlements where id=?", BigDecimal.class, id)).isEqualByComparingTo(originalTotal);
    }

    // ---- the REAL generate() path -------------------------------------------------------------------------------

    private TerminalSettlement generate() {
        return terminal.generate(subject.getId(), SeparationType.SUPERANNUATION, SEPARATION, null, BigDecimal.ZERO, preparer.getId());
    }
    private void payFixtureForGenerate() {
        // The isolated B117 baseline deliberately seeds NO DA history (reference data awaiting confirmation): this test creates the minimum synthetic IDA rate it needs - test-only, never a production rate.
        daRates.findByScaleTypeAndEffectiveFrom(ScaleType.IDA, LocalDate.of(2000, 1, 1)).orElseGet(() -> daRates.saveAndFlush(new DaRateHistory(ScaleType.IDA, LocalDate.of(2000, 1, 1), new BigDecimal("10.00"), true)));
        GradeScaleMaster scale = scales.findAll().stream().filter(x -> x.getScaleType() == ScaleType.IDA).findFirst().orElseThrow();
        fixations.saveAndFlush(new RegularPayFixation(subject, scale, new BigDecimal("60000.00"), LocalDate.of(2020, 1, 1)));
        bankAccounts.saveAndFlush(new EmployeeBankAccount(subject, "Bank", "Branch", "1234567890", "IFSC0000001"));
    }

    @Test void realGenerate_readsAuthoritativeElHpl_capturesBoundary_elFirst_hplShortfall_ceiling_freezesPay_debitsNothing_andBoundaryDrivesStaleProtection() {
        payFixtureForGenerate(); open(el, "250"); open(hpl, "80");
        TerminalLeaveVerificationService.Boundary before = verification.currentBoundary(subject.getId(), YEAR);
        TerminalSettlement a = generate(); Long aId = a.getId();

        assertThat(a.getElDaysEncashed()).as("EL first").isEqualByComparingTo("250");
        assertThat(a.getHplDaysEncashed()).as("HPL fills the shortfall to the 300 ceiling (50 of 80)").isEqualByComparingTo("50");
        assertThat(a.getElBalanceAtRetirement()).isEqualByComparingTo("250"); assertThat(a.getHplBalanceAtRetirement()).isEqualByComparingTo("80");
        BigDecimal da = daRates.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(ScaleType.IDA, SEPARATION).orElseThrow().getDaPercentage();
        assertThat(a.getLastBasicPay()).as("frozen pay snapshot").isEqualByComparingTo("60000.00"); assertThat(a.getDaRatePercentage()).isEqualByComparingTo(da);
        assertThat(a.getTotalLeaveEncashment()).isEqualByComparingTo(terminalSource.entitlement(new BigDecimal("60000.00"), da, new BigDecimal("250"), new BigDecimal("50")));
        assertThat(a.getBoundaryLedgerEntryId()).as("statutory ledger boundary captured").isEqualTo(before.ledgerEntryId());
        assertThat(a.getBoundaryElVersion()).as("EL projection version captured").isEqualTo(before.elVersion()).isNotNull();
        assertThat(a.getBoundaryHplVersion()).as("HPL projection version captured").isEqualTo(before.hplVersion()).isNotNull();
        assertThat(a.getPreparedBy().getId()).isEqualTo(preparer.getId()); assertThat(a.getStatus()).isEqualTo(TerminalSettlementStatus.DRAFT);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", subject.getId())).as("generating a candidate debits no leave").isZero();
        assertThat(count("select count(*) from terminal_settlement_beneficiaries where settlement_id=?", aId)).isEqualTo(1);

        physicalReserve("5", 0);                                                       // statutory EL moves after the candidate was generated
        assertThatThrownBy(() -> verification.verify(aId, verifier.getId(), null)).as("the generated boundary participates in stale protection").isInstanceOf(TerminalLeaveBalanceChangedException.class);

        TerminalSettlement b = generate(); Long bId = b.getId();                       // refreshed candidate sees the reservation: 245 available
        assertThat(b.getElDaysEncashed()).isEqualByComparingTo("245"); assertThat(b.getHplDaysEncashed()).isEqualByComparingTo("55");
        assertThat(b.getElDaysEncashed().add(b.getHplDaysEncashed())).isEqualByComparingTo("300");
        verification.verify(bId, verifier.getId(), null);
        terminal.approve(bId, approver.getId());                                       // continues through verification and approval on the generated boundary
        assertThat(projection(el)).isEqualByComparingTo("5"); assertThat(reserved(el)).isEqualByComparingTo("5");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_EL_ENCASHMENT' and delta_days=-245", subject.getId())).isEqualTo(1);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='TERMINAL_HPL_ENCASHMENT' and delta_days=-55", subject.getId())).isEqualTo(1);
    }

    @Test void realGenerate_aggregateCeilingCapsElAtThreeHundredAndTakesNoHpl() {
        payFixtureForGenerate(); open(el, "320"); open(hpl, "80");
        TerminalSettlement s = generate();
        assertThat(s.getElDaysEncashed()).isEqualByComparingTo("300"); assertThat(s.getHplDaysEncashed()).isEqualByComparingTo("0");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and delta_days<0", subject.getId())).isZero();
    }
}
