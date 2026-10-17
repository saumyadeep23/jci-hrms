package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveRecordCardEntryResponse;
import in.gov.jci.hrms.dto.LeaveRecordCardResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Late-attendance CL penalty condonation / administrative correction against the real database and the REAL automatic penalty engine
 * (AttendanceLeaveDeductionService produces every penalty under test). Uniquely named fixtures are left behind because the ledger is immutable.
 */
@SpringBootTest
class LatePenaltyCondonationIT {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000));
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired LatePenaltyCondonationService condonation; @Autowired LatePenaltyReversalService reversals; @Autowired AttendanceLeaveDeductionService penaltyEngine;
    @Autowired LeaveRecordCardService recordCard; @Autowired LeaveBalanceRepository balances; @Autowired LeaveTypeRepository leaveTypes; @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations; @Autowired DailyAttendanceRepository attendance;
    @Autowired LeaveLedgerEntryRepository ledger; @Autowired PlatformTransactionManager txm; @Autowired JdbcTemplate jdbc;

    TransactionTemplate tx; int seq; Employee worker, approver1, approver2, admin, outsider; LeaveType cl; LocalDate lateDay, oldDay;

    @BeforeEach void setUp() {
        tx = new TransactionTemplate(txm); seq = SEQ.incrementAndGet();
        cl = leaveTypes.findByCode("CL").orElseThrow();
        Department d = departments.save(new Department("LP" + seq, "LP Dept " + seq));
        Designation g = designations.save(new Designation("LP Officer " + seq));
        worker = emp("LPW", d, g); approver1 = emp("LPA", d, g); approver2 = emp("LPB", d, g); admin = emp("LPC", d, g); outsider = emp("LPD", d, g);
        lateDay = LocalDate.now(IST).minusDays(1);
        oldDay = LocalDate.now(IST).minusDays(45);
        tx.executeWithoutResult(s -> balances.saveAndFlush(new LeaveBalance(worker, cl, lateDay.getYear(), new BigDecimal("8"))));
        if (oldDay.getYear() != lateDay.getYear()) tx.executeWithoutResult(s -> balances.saveAndFlush(new LeaveBalance(worker, cl, oldDay.getYear(), new BigDecimal("8"))));
    }
    private Employee emp(String prefix, Department d, Designation g) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Late", prefix, prefix.toLowerCase() + seq + "@example.com", LocalDate.of(2010, 1, 1), d, g);
        e.setCpfAcNo(prefix + seq);
        e.setPanNumber("ZT" + prefix.charAt(2) + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26) + String.format("%04d", (seq / 676) % 10_000) + "Z");
        return employees.save(e);
    }
    /** A penalty produced by the real automatic engine: PRESENT-but-late day -> 0.5 CL debit. Returns the original ledger entry id. */
    private Long penalty(LocalDate day) {
        return tx.execute(s -> {
            DailyAttendance a = attendance.saveAndFlush(new DailyAttendance(worker, day, AttendanceStatus.PRESENT));
            penaltyEngine.debitForUnauthorizedAttendance(worker, a);
            attendance.saveAndFlush(a);
            return ledger.findByRelatedDailyAttendanceIdAndSource(a.getId(), LeaveLedgerSource.AUTO_LATE_DEDUCTION).orElseThrow().getId();
        });
    }
    private LatePenaltyReversalRequest request() {
        return condonation.requestCondonation(worker.getId(), lateDay, "Bus breakdown on the way to office", worker.getId(), false);
    }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }
    private BigDecimal used() { return balances.findByEmployeeIdAndLeaveTypeIdAndYear(worker.getId(), cl.getId(), lateDay.getYear()).orElseThrow().getUsedDays(); }
    private int reversalsOf(Long debitId) { return count("select count(*) from leave_ledger_entries where reversal_of_entry_id=?", debitId); }

    @Test void originalDebitIsImmutable_andSurvivesEveryOutcome() {
        Long debit = penalty(lateDay);
        assertThat(used()).isEqualByComparingTo("0.5");
        assertThatThrownBy(() -> jdbc.update("update leave_ledger_entries set delta_days = 0 where id = ?", debit)).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("delete from leave_ledger_entries where id = ?", debit)).hasMessageContaining("immutable");
        var r = request();
        condonation.decide(r.getId(), true, "verified with transport advisory", approver1.getId(), true);
        var row = jdbc.queryForMap("select delta_days, source, reversal_of_entry_id from leave_ledger_entries where id = ?", debit);
        assertThat((BigDecimal) row.get("delta_days")).isEqualByComparingTo("-0.5");
        assertThat(row.get("source")).isEqualTo("AUTO_LATE_DEDUCTION");
        assertThat(row.get("reversal_of_entry_id")).isNull();
    }

    @Test void approvedCondonation_postsOneLinkedPlusHalfDayReversalWithFullMetadata() {
        Long debit = penalty(lateDay);
        var r = request();
        assertThat(r.getStatus()).isEqualTo(LatePenaltyReversalRequest.Status.PENDING); assertThat(r.getWindowDaysApplied()).isEqualTo(3);
        assertThat(reversalsOf(debit)).isZero();
        var done = condonation.decide(r.getId(), true, "approved", approver1.getId(), true);
        assertThat(done.getStatus()).isEqualTo(LatePenaltyReversalRequest.Status.APPROVED);
        var e = ledger.findByEmployeeId(worker.getId()).stream().filter(x -> x.getReversalOf() != null && x.getReversalOf().getId().equals(debit)).findFirst().orElseThrow();
        assertThat(e.getDeltaDays()).isEqualByComparingTo("0.5");
        assertThat(e.getSource()).isEqualTo(LeaveLedgerSource.ATTENDANCE_PENALTY_REFUND);
        assertThat(jdbc.queryForObject("select a.attendance_date from leave_ledger_entries l join daily_attendance a on a.id = l.related_daily_attendance_id where l.id = ?", java.sql.Date.class, e.getId()).toLocalDate()).isEqualTo(lateDay);
        assertThat(e.getApproverEmployee().getId()).isEqualTo(approver1.getId()); assertThat(e.getActorEmployee().getId()).isEqualTo(approver1.getId());
        assertThat(e.getTransactionCategory()).isEqualTo("LATE_PENALTY_REVERSAL");
        assertThat(e.getSanctionReference()).isEqualTo("LATE-PENALTY-CONDONATION/REQ-" + r.getId());
        assertThat(e.getPreBalance()).isEqualByComparingTo("7.5"); assertThat(e.getPostBalance()).isEqualByComparingTo("8");
        assertThat(e.getDescription()).contains("Bus breakdown");
        assertThat(used()).isEqualByComparingTo("0");
        assertThat(attendance.findByEmployeeIdAndAttendanceDate(worker.getId(), lateDay).orElseThrow().isAutoPenaltyDebited()).isFalse();
        assertThat(jdbc.queryForList("select event_type from late_penalty_reversal_events where request_id=? order by id", String.class, r.getId()))
                .containsExactly("CONDONATION_REQUESTED", "CONDONATION_APPROVED");
    }

    @Test void rejectedCondonation_leavesTheDebit_andNeedsAReason() {
        Long debit = penalty(lateDay);
        var r = request();
        assertThatThrownBy(() -> condonation.decide(r.getId(), false, "  ", approver1.getId(), true)).hasMessageContaining("REASON_REQUIRED");
        var done = condonation.decide(r.getId(), false, "No supporting evidence produced", approver1.getId(), true);
        assertThat(done.getStatus()).isEqualTo(LatePenaltyReversalRequest.Status.REJECTED);
        assertThat(reversalsOf(debit)).isZero(); assertThat(used()).isEqualByComparingTo("0.5");
        assertThatThrownBy(() -> condonation.decide(r.getId(), true, "change of mind", approver2.getId(), true)).hasMessageContaining("ALREADY_DECIDED");
        assertThat(reversalsOf(debit)).isZero();
    }

    @Test void administrativeCorrection_postsLinkedReversal_withActorReasonAndAudit_reasonMandatory() {
        Long debit = penalty(lateDay);
        assertThatThrownBy(() -> condonation.administrativeCorrection(debit, "  ", admin.getId())).hasMessageContaining("REASON_REQUIRED");
        assertThat(reversalsOf(debit)).isZero();
        var r = condonation.administrativeCorrection(debit, "Biometric device clock was 40 minutes fast on this day", admin.getId());
        assertThat(r.getRequestType()).isEqualTo(LatePenaltyReversalRequest.Type.ADMIN_CORRECTION); assertThat(r.getStatus()).isEqualTo(LatePenaltyReversalRequest.Status.APPROVED);
        var e = ledger.findByEmployeeId(worker.getId()).stream().filter(x -> x.getReversalOf() != null && x.getReversalOf().getId().equals(debit)).findFirst().orElseThrow();
        assertThat(e.getActorEmployee().getId()).isEqualTo(admin.getId()); assertThat(e.getSanctionReference()).isEqualTo("LATE-PENALTY-ADMIN-CORRECTION/DEBIT-" + debit);
        assertThat(e.getDescription()).contains("Biometric device clock"); assertThat(used()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForList("select event_type from late_penalty_reversal_events where request_id=?", String.class, r.getId())).containsExactly("ADMIN_CORRECTION_POSTED");
    }

    @Test void unauthorizedActorCannotDecide_anAuthorityWithoutThePermissionOrRoutingIsRefused() {
        penalty(lateDay);
        var r = request();
        assertThatThrownBy(() -> condonation.decide(r.getId(), true, "ok", outsider.getId(), false)).isInstanceOf(AccessDeniedException.class);
        assertThat(count("select count(*) from late_penalty_reversal_requests where id=? and status='PENDING'", r.getId())).isEqualTo(1);
        assertThat(count("select count(*) from leave_ledger_entries where reversal_of_entry_id is not null and employee_id=?", worker.getId())).isZero();
    }

    @Test void noSelfApproval_employeeRequesterAndAdministrator() {
        Long debit = penalty(lateDay);
        var own = request();
        assertThatThrownBy(() -> condonation.decide(own.getId(), true, "self", worker.getId(), true)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> condonation.administrativeCorrection(debit, "correcting my own penalty", worker.getId())).isInstanceOf(AccessDeniedException.class);
        // a request raised on the employee's behalf cannot be decided by whoever raised it
        Long second = penalty(lateDay.minusDays(1));
        var onBehalf = condonation.requestCondonation(worker.getId(), lateDay.minusDays(1), "Raised by HR on behalf", admin.getId(), true);
        assertThatThrownBy(() -> condonation.decide(onBehalf.getId(), true, "self", admin.getId(), true)).isInstanceOf(AccessDeniedException.class);
        assertThat(reversalsOf(debit) + reversalsOf(second)).isZero();
        // the database backs the rule up
        assertThatThrownBy(() -> jdbc.update("update late_penalty_reversal_requests set status='APPROVED', decided_at=now(), decided_by_employee_id=?, reversal_ledger_entry_id=? where id=?",
                worker.getId(), debit, own.getId())).hasMessageContaining("ck_lpr_");
    }

    @Test void requestingForAnotherEmployeeNeedsTheRbacPermission() {
        penalty(lateDay);
        assertThatThrownBy(() -> condonation.requestCondonation(worker.getId(), lateDay, "trying on behalf", outsider.getId(), false)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> condonation.requestCondonation(worker.getId(), lateDay, "  ", worker.getId(), false)).hasMessageContaining("REASON_REQUIRED");
    }

    @Test void systemAdminHasNoImplicitAuthority_permissionsAreSeededToHrRolesOnly() {
        for (String p : List.of("ATTENDANCE_LATE_CONDONATION_REQUEST", "ATTENDANCE_LATE_CONDONATION_VIEW", "ATTENDANCE_LATE_CONDONATION_APPROVE", "ATTENDANCE_CL_PENALTY_REVERSE")) {
            assertThat(count("select count(*) from permissions where code=?", p)).as(p + " exists").isEqualTo(1);
            assertThat(count("select count(*) from role_permissions where permission_code=? and role_code in ('SYSTEM_ADMIN','SUPER_ADMIN')", p)).as(p + " never granted to SYSTEM_ADMIN").isZero();
            assertThat(count("select count(*) from role_permissions where permission_code=? and role_code like 'HR%'", p)).as(p + " mapped to an HR role").isPositive();
        }
        // The approver never being the employee, and no permission-less caller succeeding, is the service-level half of the same rule (see the two tests above).
    }

    @Test void duplicateApproval_sequentialDoubleClickOrRetry_postsExactlyOneReversal() {
        Long debit = penalty(lateDay);
        var r = request();
        condonation.decide(r.getId(), true, "ok", approver1.getId(), true);
        assertThatThrownBy(() -> condonation.decide(r.getId(), true, "retry", approver1.getId(), true)).hasMessageContaining("ALREADY_DECIDED");
        assertThatThrownBy(() -> condonation.decide(r.getId(), true, "second officer", approver2.getId(), true)).hasMessageContaining("ALREADY_DECIDED");
        assertThat(reversalsOf(debit)).isEqualTo(1); assertThat(used()).isEqualByComparingTo("0");
    }

    @Test void concurrentApprovalsByTwoApprovers_postExactlyOneReversal() throws Exception {
        Long debit = penalty(lateDay);
        var r = request();
        List<Object> outcomes = race(() -> condonation.decide(r.getId(), true, "a", approver1.getId(), true), () -> condonation.decide(r.getId(), true, "b", approver2.getId(), true));
        assertThat(outcomes.stream().filter(o -> o instanceof LatePenaltyReversalRequest).count()).isEqualTo(1);
        assertThat(outcomes.stream().filter(o -> o instanceof Throwable).count()).isEqualTo(1);
        assertThat(reversalsOf(debit)).isEqualTo(1); assertThat(used()).isEqualByComparingTo("0");
    }

    @Test void condonationApprovalRacingAnAdministrativeCorrection_postsExactlyOneReversal() throws Exception {
        Long debit = penalty(lateDay);
        var r = request();
        List<Object> outcomes = race(() -> condonation.decide(r.getId(), true, "a", approver1.getId(), true), () -> condonation.administrativeCorrection(debit, "Administrative fix of the same penalty", admin.getId()));
        assertThat(outcomes.stream().filter(o -> !(o instanceof Throwable)).count()).isEqualTo(1);
        assertThat(reversalsOf(debit)).isEqualTo(1); assertThat(used()).isEqualByComparingTo("0");
    }

    @Test void correctionAfterAnApprovedCondonation_isRefused() {
        Long debit = penalty(lateDay);
        condonation.decide(request().getId(), true, "ok", approver1.getId(), true);
        assertThatThrownBy(() -> condonation.administrativeCorrection(debit, "Second correction of the same penalty", admin.getId())).hasMessageContaining("PENALTY_ALREADY_REVERSED");
        assertThat(reversalsOf(debit)).isEqualTo(1);
        assertThatThrownBy(() -> request()).hasMessageContaining("PENALTY_ALREADY_REVERSED");
    }

    @Test void condonationCannotBeRequestedTwiceWhilePending() {
        penalty(lateDay);
        request();
        assertThatThrownBy(() -> request()).hasMessageContaining("CONDONATION_ALREADY_PENDING");
    }

    @Test void expiredWindow_refusesCondonation_butAdministrativeCorrectionRemainsAvailable() {
        Long debit = penalty(oldDay);
        assertThatThrownBy(() -> condonation.requestCondonation(worker.getId(), oldDay, "Too late to ask normally", worker.getId(), false)).hasMessageContaining("CONDONATION_WINDOW_EXPIRED");
        condonation.administrativeCorrection(debit, "Approved by the competent authority after the window", admin.getId());
        assertThat(reversalsOf(debit)).isEqualTo(1);
    }

    @Test void balanceReconciles_andRecordCardShowsPenaltyAndReversalWithRunningBalance() {
        Long debit = penalty(lateDay);
        condonation.decide(request().getId(), true, "ok", approver1.getId(), true);
        BigDecimal ledgerSum = ledger.findByEmployeeId(worker.getId()).stream().filter(e -> e.getLeaveType().getId().equals(cl.getId())).map(LeaveLedgerEntry::getDeltaDays).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(ledgerSum).isEqualByComparingTo("0");
        LeaveBalance b = balances.findByEmployeeIdAndLeaveTypeIdAndYear(worker.getId(), cl.getId(), lateDay.getYear()).orElseThrow();
        assertThat(b.getCreditedDays().subtract(b.getUsedDays())).isEqualByComparingTo("8");

        LeaveRecordCardResponse card = recordCard.get(worker.getId(), lateDay.getYear()).stream().filter(c -> c.leaveTypeCode().equals("CL")).findFirst().orElseThrow();
        List<LeaveRecordCardEntryResponse> lines = card.entries();
        assertThat(lines).extracting(LeaveRecordCardEntryResponse::transactionType).containsExactly("LATE_ATTENDANCE_DEDUCTION", "REVERSAL");
        assertThat(lines.get(0).deltaDays()).isEqualByComparingTo("-0.5"); assertThat(lines.get(0).closingBalance()).isEqualByComparingTo("7.5");
        assertThat(lines.get(1).deltaDays()).isEqualByComparingTo("0.5"); assertThat(lines.get(1).closingBalance()).isEqualByComparingTo("8");
        assertThat(lines.get(1).reason()).contains("[reverses ledger #" + debit + "]"); assertThat(lines.get(1).sanctioningAuthority()).contains("LPA");
        assertThat(card.closingBalance()).isEqualByComparingTo(card.openingBalance());
    }

    @Test void linkageIsRetained_andASecondReversalOfTheSameDebitIsImpossible() {
        Long debit = penalty(lateDay);
        var done = condonation.decide(request().getId(), true, "ok", approver1.getId(), true);
        var linked = jdbc.queryForMap("select r.original_ledger_entry_id, r.reversal_ledger_entry_id, l.reversal_of_entry_id from late_penalty_reversal_requests r join leave_ledger_entries l on l.id = r.reversal_ledger_entry_id where r.id = ?", done.getId());
        assertThat(((Number) linked.get("original_ledger_entry_id")).longValue()).isEqualTo(debit); assertThat(((Number) linked.get("reversal_of_entry_id")).longValue()).isEqualTo(debit);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> reversals.reverse(debit, LatePenaltyReversalService.Origin.REGULARIZATION, approver2, approver2, null, "again"))).hasMessageContaining("PENALTY_ALREADY_REVERSED");
        assertThatThrownBy(() -> jdbc.update("insert into leave_ledger_entries(employee_id, leave_type_id, entry_date, delta_days, description, source, reversal_of_entry_id) values (?,?,?,?,?,?,?)",
                worker.getId(), cl.getId(), lateDay, new BigDecimal("0.5"), "duplicate", "ATTENDANCE_PENALTY_REFUND", debit)).hasMessageContaining("uq_leave_ledger_reversal_once");
        assertThatThrownBy(() -> jdbc.update("update late_penalty_reversal_requests set decision_remarks='tamper' where id=?", done.getId())).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("delete from late_penalty_reversal_events where request_id=?", done.getId())).hasMessageContaining("append-only");
    }

    @Test void regularizationApprovalGoesThroughTheSameLinkedReversal_andIsIdempotent() {
        Long debit = penalty(lateDay);
        LeaveLedgerEntry e = tx.execute(s -> reversals.reverse(debit, LatePenaltyReversalService.Origin.REGULARIZATION, approver1, approver1, null, "Regularization application 1 approved"));
        assertThat(e.getReversalOf().getId()).isEqualTo(debit); assertThat(e.getSanctionReference()).isEqualTo("ATTENDANCE-REGULARIZATION/DEBIT-" + debit);
        assertThat(reversals.isReversed(debit)).isTrue();
        assertThatThrownBy(() -> request()).hasMessageContaining("PENALTY_ALREADY_REVERSED");
        // the automatic engine must NOT re-debit a day whose penalty was reversed
        tx.executeWithoutResult(s -> penaltyEngine.debitForUnauthorizedAttendance(worker, attendance.findByEmployeeIdAndAttendanceDate(worker.getId(), lateDay).orElseThrow()));
        assertThat(count("select count(*) from leave_ledger_entries where related_daily_attendance_id is not null and source='AUTO_LATE_DEDUCTION' and employee_id=?", worker.getId())).isEqualTo(1);
    }

    @Test void aPenaltyThatFellToLwp_isNotReversibleThroughTheLeaveLedger_payrollCorrectionGap() {
        Employee noBalance = emp("LPN", departments.findAll().get(0), designations.findAll().get(0));
        Long debit = tx.execute(s -> {
            DailyAttendance a = attendance.saveAndFlush(new DailyAttendance(noBalance, lateDay, AttendanceStatus.PRESENT));
            penaltyEngine.debitForUnauthorizedAttendance(noBalance, a);
            return ledger.findByRelatedDailyAttendanceIdAndSource(a.getId(), LeaveLedgerSource.AUTO_LATE_DEDUCTION).orElseThrow().getId();
        });
        assertThat(jdbc.queryForObject("select t.code from leave_ledger_entries l join leave_types t on t.id = l.leave_type_id where l.id = ?", String.class, debit)).isEqualTo("LWP");
        assertThatThrownBy(() -> condonation.requestCondonation(noBalance.getId(), lateDay, "LWP day condonation", noBalance.getId(), false)).hasMessageContaining("LWP_PENALTY_REQUIRES_PAYROLL_CORRECTION");
        assertThatThrownBy(() -> condonation.administrativeCorrection(debit, "LWP day administrative fix", admin.getId())).hasMessageContaining("LWP_PENALTY_REQUIRES_PAYROLL_CORRECTION");
        assertThat(reversalsOf(debit)).isZero();
    }

    @Test void queueAndEssViewsReflectStatusAndActionAvailability() {
        Long debit = penalty(lateDay);
        var all = new LatePenaltyCondonationService.Authority() {
            public boolean canView(Long e) { return true; } public boolean canRequestFor(Long e) { return true; }
            public boolean canDecide(Long e) { return true; } public boolean canReverse(Long e) { return true; }
        };
        var before = condonation.queue(worker.getId(), lateDay, lateDay, null, null, admin.getId(), all);
        assertThat(before).hasSize(1); assertThat(before.get(0).status()).isEqualTo("NO_REQUEST"); assertThat(before.get(0).canReverse()).isTrue(); assertThat(before.get(0).canDecide()).isFalse();
        var r = request();
        var pending = condonation.queue(worker.getId(), lateDay, lateDay, "PENDING", "CONDONATION", admin.getId(), all).get(0);
        assertThat(pending.requestId()).isEqualTo(r.getId()); assertThat(pending.canDecide()).isTrue(); assertThat(pending.canReverse()).isFalse(); assertThat(pending.windowOpen()).isTrue();
        assertThat(condonation.queue(worker.getId(), lateDay, lateDay, "PENDING", "CONDONATION", worker.getId(), all).get(0).canDecide()).as("the employee never sees a decide action on their own request").isFalse();
        condonation.decide(r.getId(), true, "ok", approver1.getId(), true);
        var mine = condonation.mine(worker.getId(), lateDay, lateDay);
        assertThat(mine).hasSize(1); assertThat(mine.get(0).status()).isEqualTo("APPROVED"); assertThat(mine.get(0).reversalLedgerEntryId()).isNotNull();
        assertThat(mine.get(0).balanceBefore()).isEqualByComparingTo("7.5"); assertThat(mine.get(0).balanceAfter()).isEqualByComparingTo("8");
        assertThat(mine.get(0).canRequest() || mine.get(0).canDecide() || mine.get(0).canReverse()).isFalse(); assertThat(debit).isNotNull();
    }

    /** Runs both actions at the same instant on separate connections; returns each outcome (the result, or the Throwable it ended in). */
    private List<Object> race(Callable<Object> a, Callable<Object> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2); CountDownLatch start = new CountDownLatch(1); List<Future<Object>> fs = new ArrayList<>();
        for (Callable<Object> c : List.of(a, b)) fs.add(pool.submit(() -> { start.await(); try { return c.call(); } catch (Throwable t) { return t; } }));
        start.countDown(); List<Object> out = new ArrayList<>(); for (Future<Object> f : fs) out.add(f.get(60, TimeUnit.SECONDS)); pool.shutdown(); return out;
    }
}
