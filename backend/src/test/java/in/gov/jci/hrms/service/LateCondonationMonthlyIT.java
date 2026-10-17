package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveRecordCardEntryResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.entity.LateCondonationCycle.Status;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.LateCondonationAuthorityService.Decision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The final JCI monthly governance workflow against the real DB, the real automatic penalty engine and the accepted central reversal. */
@SpringBootTest
class LateCondonationMonthlyIT extends LateCondonationFixture {
    @Autowired LateCondonationCycleService cycles; @Autowired LateCondonationAuthorityService authority; @Autowired LateCondonationReportService reports;
    @Autowired LateCondonationRecordRepository records; @Autowired LateCondonationBatchRepository batchRepo; @Autowired LatePenaltyReversalService reversals;
    @Autowired LatePenaltyCondonationService legacy; @Autowired LeaveRecordCardService recordCard; @Autowired PayrollComputationService payroll;

    Long p1, p2, pField;   // hoEmp1 x2 (HoD batch), fieldEmp x1 (RM batch)

    @BeforeEach void setUp() {
        buildFixture();
        balance(hoEmp1, year); balance(hoEmp2, year); balance(fieldEmp, year); balance(hod, year);
        p1 = penalty(hoEmp1, day(2)); p2 = penalty(hoEmp1, day(5)); pField = penalty(fieldEmp, day(3));
    }
    @AfterEach void tearDown() { removeAssignments(); }

    private LateCondonationCycle open() { return cycles.open(year, month, maker.getId()); }
    private LateCondonationCycle toForwarded() {
        LateCondonationCycle c = open(); cycles.submit(c.getId(), maker.getId()); cycles.accept(c.getId(), admin.getId()); return cycles.forward(c.getId(), admin.getId());
    }
    private List<LateCondonationRecord> recs(Long cycleId) { return records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(cycleId); }
    private LateCondonationRecord rec(Long cycleId, Employee e, int offset) { return recs(cycleId).stream().filter(r -> r.getEmployeeId().equals(e.getId()) && r.getAttendanceDate().equals(day(offset))).findFirst().orElseThrow(); }
    private LateCondonationBatch batchOf(Long cycleId, Employee authorityEmp) { return batchRepo.findByCycleIdOrderByIdAsc(cycleId).stream().filter(b -> b.getAuthorityEmployeeId().equals(authorityEmp.getId())).findFirst().orElseThrow(); }
    private int reversalsOf(Long debit) { return count("select count(*) from leave_ledger_entries where reversal_of_entry_id = ?", debit); }
    private String name(Employee e) { return employees.findById(e.getId()).orElseThrow().getFullName(); }
    private Status status(Long id) { return cycleRepo.findById(id).orElseThrow().getStatus(); }

    @Test void rbacSeed_makerPreparesAndSubmits_adminScrutinisesForwardsCompilesPostsAndCloses_noSystemOrSuperAdminGrant() {
        java.util.function.Function<String, List<String>> perms = role -> jdbc.queryForList("select permission_code from role_permissions where role_code = ? and permission_code like 'LATE_CONDONATION_%'", String.class, role);
        assertThat(perms.apply("HR_MAKER_PERS")).containsExactlyInAnyOrder("LATE_CONDONATION_VIEW", "LATE_CONDONATION_PREPARE", "LATE_CONDONATION_SUBMIT");
        assertThat(perms.apply("HR_ADMIN_PERS")).containsExactlyInAnyOrder("LATE_CONDONATION_VIEW", "LATE_CONDONATION_HR_REVIEW", "LATE_CONDONATION_RETURN_TO_MAKER", "LATE_CONDONATION_FORWARD",
                "LATE_CONDONATION_COMPILE", "LATE_CONDONATION_POST_REVERSAL", "LATE_CONDONATION_CLOSE_CYCLE", "LATE_CONDONATION_REPORT");
        assertThat(perms.apply("SYSTEM_ADMIN")).isEmpty(); assertThat(perms.apply("SUPER_ADMIN")).isEmpty();
        assertThat(count("select count(*) from permissions where code like 'LATE_CONDONATION_%'")).isEqualTo(10);
    }

    // ---- period / uniqueness / population -------------------------------------------------------------------------

    @Test void payrollPeriodIs26To25_notTheCalendarMonth_andPayrollCalculationIsUnchanged() {
        var sep = cycles.period(2026, 9);
        assertThat(sep.startDate()).isEqualTo(LocalDate.of(2026, 8, 26)); assertThat(sep.endDate()).isEqualTo(LocalDate.of(2026, 9, 25));
        assertThat(cycles.period(2026, 1).startDate()).isEqualTo(LocalDate.of(2025, 12, 26));
        var payrollSays = payroll.deriveCycleDates(2026, 9);
        assertThat(payrollSays.startDate()).isEqualTo(sep.startDate()); assertThat(payrollSays.endDate()).isEqualTo(sep.endDate());
        assertThat(LateCondonationReportService.periodLabel(sep.startDate(), sep.endDate())).isEqualTo("26-Aug-2026 to 25-Sep-2026");
        assertThatThrownBy(() -> cycles.period(2026, 13)).hasMessageContaining("INVALID_PAYROLL_MONTH");
    }

    @Test void oneCyclePerPayrollPeriod_serviceIsIdempotent_databaseRejectsDuplicatesAndNon26To25Windows() {
        LateCondonationCycle c = open();
        assertThat(c.getPeriodStart()).isEqualTo(periodStart); assertThat(c.getPeriodEnd()).isEqualTo(periodEnd);
        assertThat(open().getId()).isEqualTo(c.getId());
        assertThatThrownBy(() -> jdbc.update("insert into late_condonation_cycles(payroll_year,payroll_month,period_start,period_end,opened_by_employee_id) values (?,?,?,?,?)",
                year, month, java.sql.Date.valueOf(periodStart), java.sql.Date.valueOf(periodEnd), maker.getId())).hasMessageContaining("uq_lcc_");
        assertThatThrownBy(() -> jdbc.update("insert into late_condonation_cycles(payroll_year,payroll_month,period_start,period_end,opened_by_employee_id) values (?,?,?,?,?)",
                year, 1, java.sql.Date.valueOf(LocalDate.of(year, 1, 1)), java.sql.Date.valueOf(LocalDate.of(year, 1, 31)), maker.getId())).hasMessageContaining("ck_lcc_payroll_window");
    }

    @Test void cycleIsPopulatedFromTheExistingAutomaticPenalties_noDuplicates_noReversedCases_refreshAddsOnlyNewOnes() {
        Long reversedDebit = penalty(hoEmp2, day(6));
        tx.executeWithoutResult(s -> reversals.reverse(reversedDebit, LatePenaltyReversalService.Origin.ADMIN_CORRECTION, admin, admin, null, "correction before the cycle"));
        LateCondonationCycle c = open();
        List<LateCondonationRecord> rs = recs(c.getId());
        assertThat(rs).extracting(LateCondonationRecord::getPenaltyLedgerEntryId).containsExactlyInAnyOrder(p1, p2, pField);       // linked to the ORIGINAL debits, the reversed one left out
        assertThat(rs).allSatisfy(r -> { assertThat(r.getStatus()).isEqualTo(LateCondonationRecord.Status.PREPARED); assertThat(r.getPenaltyDays()).isEqualByComparingTo("0.5"); assertThat(r.getLeaveTypeCode()).isEqualTo("CL"); });
        assertThat(rec(c.getId(), hoEmp1, 2).getLateInstance()).isEqualTo(1); assertThat(rec(c.getId(), hoEmp1, 5).getLateInstance()).isEqualTo(2);
        assertThat(cycles.refresh(c.getId(), maker.getId())).isZero();
        Long later = penalty(hoEmp2, day(8));
        assertThat(cycles.refresh(c.getId(), maker.getId())).isEqualTo(1);
        assertThat(recs(c.getId())).hasSize(4).extracting(LateCondonationRecord::getPenaltyLedgerEntryId).contains(later);
        assertThat(count("select count(*) from late_condonation_records where penalty_ledger_entry_id = ?", p1)).isEqualTo(1);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id = ? and source = 'AUTO_LATE_DEDUCTION'", hoEmp1.getId())).as("no new penalty is ever generated").isEqualTo(2);
    }

    // ---- Maker -> HR Admin ------------------------------------------------------------------------------------------

    @Test void makerPreparesAndSubmits_snapshotIsFrozen_makerCannotReviewOwnSubmission_adminReturnsThenAccepts() {
        LateCondonationCycle c = open();
        var r = rec(c.getId(), hoEmp1, 2);
        cycles.prepare(r.getId(), "Punch device offline that morning", true, maker.getId());
        assertThatThrownBy(() -> cycles.prepare(r.getId(), "  ", true, maker.getId())).hasMessageContaining("REMARK_REQUIRED");
        cycles.submit(c.getId(), maker.getId());
        assertThat(status(c.getId())).isEqualTo(Status.SUBMITTED_TO_HR_ADMIN);
        assertThatThrownBy(() -> cycles.prepare(r.getId(), "casual edit after submission", false, maker.getId())).hasMessageContaining("INVALID_CYCLE_STATE");
        assertThatThrownBy(() -> jdbc.update("update late_condonation_records set prep_remarks = 'tamper' where id = ?", r.getId())).hasMessageContaining("frozen once submitted");
        assertThatThrownBy(() -> cycles.accept(c.getId(), maker.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> cycles.returnToMaker(c.getId(), "not enough detail", maker.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> cycles.returnToMaker(c.getId(), " ", admin.getId())).hasMessageContaining("REASON_REQUIRED");
        cycles.returnToMaker(c.getId(), "Please attach the device log", admin.getId());
        assertThat(status(c.getId())).isEqualTo(Status.RETURNED_TO_MAKER);
        cycles.prepare(r.getId(), "Device log attached", false, maker.getId());
        cycles.submit(c.getId(), maker.getId()); cycles.accept(c.getId(), admin.getId());
        assertThat(status(c.getId())).isEqualTo(Status.READY_FOR_AUTHORITY);
        assertThat(cycles.forward(c.getId(), admin.getId()).getStatus()).isEqualTo(Status.FORWARDED_TO_AUTHORITIES);
    }

    // ---- authority routing / snapshot ---------------------------------------------------------------------------------

    @Test void forwardingRoutesHeadOfficeToHoDAndFieldToRegionalManager_andFreezesTheAuthoritySnapshot() {
        LateCondonationCycle c = open(); cycles.submit(c.getId(), maker.getId()); cycles.accept(c.getId(), admin.getId());
        var preview = cycles.routingPreview(c.getId());
        assertThat(preview).allSatisfy(p -> assertThat(p.error()).isNull());
        assertThat(preview.stream().filter(p -> p.employeeCode().equals(hoEmp1.getEmployeeCode())).findFirst().orElseThrow().authorityType()).isEqualTo("HOD");
        cycles.forward(c.getId(), admin.getId());
        LateCondonationBatch hodBatch = batchOf(c.getId(), hod), rmBatch = batchOf(c.getId(), rm);
        assertThat(hodBatch.getAuthorityType()).isEqualTo(LateCondonationBatch.Type.HOD); assertThat(hodBatch.getAuthorityRoleCode()).isEqualTo("HOD");
        assertThat(rmBatch.getAuthorityType()).isEqualTo(LateCondonationBatch.Type.REGIONAL_MANAGER);
        assertThat(rec(c.getId(), hoEmp1, 2).getBatchId()).isEqualTo(hodBatch.getId()); assertThat(rec(c.getId(), fieldEmp, 3).getBatchId()).isEqualTo(rmBatch.getId());
        assertThat(status(c.getId())).isEqualTo(Status.FORWARDED_TO_AUTHORITIES);
        // later PIMS changes never rewrite the frozen assignment
        removeAssignments();
        Employee movedRm = employees.findById(rm.getId()).orElseThrow(); movedRm.setRegionalOffice(headOffice); employees.save(movedRm);
        assertThat(batchRepo.findById(rmBatch.getId()).orElseThrow().getAuthorityEmployeeId()).isEqualTo(rm.getId());
        assertThat(authority.myBatches(rm.getId())).extracting(LateCondonationAuthorityService.BatchSummary::batchId).contains(rmBatch.getId());
        assertThatThrownBy(() -> jdbc.update("update late_condonation_batches set authority_employee_id = ? where id = ?", hod.getId(), rmBatch.getId())).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("update late_condonation_records set batch_id = ? where id = ?", hodBatch.getId(), rec(c.getId(), fieldEmp, 3).getId())).hasMessageContaining("frozen authority batch");
    }

    @Test void anUnresolvableAuthorityFailsClosed_nothingIsForwarded() {
        Department noHod = departments.save(new Department("NH" + seq, "No HoD Dept " + seq));
        Employee orphan = new Employee("EMP-ORP-" + seq, "Late", "Orphan", "orp" + seq + "@example.com", LocalDate.of(2010, 1, 1), noHod, designation);
        orphan.setCpfAcNo("ORP" + seq); orphan.setPanNumber("ZTO" + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26) + String.format("%04d", (seq / 676) % 10_000) + "Z"); orphan.setRegionalOffice(headOffice);
        Employee o = employees.save(orphan); balance(o, year); penalty(o, day(4));
        LateCondonationCycle c = open(); cycles.submit(c.getId(), maker.getId()); cycles.accept(c.getId(), admin.getId());
        assertThat(cycles.routingPreview(c.getId()).stream().filter(p -> p.errorCode() != null)).extracting(LateCondonationCycleService.RoutePreview::errorCode).containsOnly("AUTHORITY_NOT_CONFIGURED");
        assertThatThrownBy(() -> cycles.forward(c.getId(), admin.getId())).hasMessageContaining("ROUTING_UNRESOLVED");
        assertThat(status(c.getId())).isEqualTo(Status.READY_FOR_AUTHORITY);
        assertThat(batchRepo.findByCycleIdOrderByIdAsc(c.getId())).isEmpty();
        assertThat(recs(c.getId())).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(LateCondonationRecord.Status.PREPARED));
    }

    // ---- authority workbench / decisions ---------------------------------------------------------------------------------

    @Test void authoritySeesOnlyAssignedBatches_andHistoryIsEmployeeSpecific() {
        LateCondonationCycle c = toForwarded();
        LateCondonationBatch hodBatch = batchOf(c.getId(), hod), rmBatch = batchOf(c.getId(), rm);
        assertThat(authority.myBatches(hod.getId())).extracting(LateCondonationAuthorityService.BatchSummary::batchId).containsExactly(hodBatch.getId());
        assertThat(authority.myBatches(outsider.getId())).isEmpty();
        var detail = authority.batch(hodBatch.getId(), hod.getId());
        assertThat(detail.employees()).extracting(LateCondonationAuthorityService.EmployeeGroup::employeeCode).containsExactly(hoEmp1.getEmployeeCode());
        assertThat(detail.employees().get(0).cases()).hasSize(2).allSatisfy(v -> { assertThat(v.leaveHead()).isEqualTo("CL"); assertThat(v.canDecide()).isTrue(); });
        assertThatThrownBy(() -> authority.batch(rmBatch.getId(), hod.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> authority.batch(hodBatch.getId(), outsider.getId())).isInstanceOf(AccessDeniedException.class);
        var history = authority.history(hodBatch.getId(), hoEmp1.getId(), hod.getId());
        assertThat(history).isNotEmpty(); assertThat(history).extracting(LateCondonationAuthorityService.HistoryItem::kind).contains("AUTOMATIC_PENALTY", "MONTHLY_CASE");
        assertThat(history.stream().filter(h -> h.kind().equals("AUTOMATIC_PENALTY")).count()).isEqualTo(2);   // hoEmp1's own two penalties, nobody else's
        assertThatThrownBy(() -> authority.history(hodBatch.getId(), fieldEmp.getId(), hod.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> authority.history(hodBatch.getId(), hoEmp1.getId(), rm.getId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test void authorityApprovesRetainsAndReturns_partialCompletionIsReported_cannotDecideUnassignedOrSelfWithoutBeingHoD() {
        LateCondonationCycle c = toForwarded();
        var a1 = rec(c.getId(), hoEmp1, 2); var a2 = rec(c.getId(), hoEmp1, 5); var f = rec(c.getId(), fieldEmp, 3);
        assertThatThrownBy(() -> authority.decide(List.of(a1.getId()), Decision.APPROVE, "ok", outsider.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> authority.decide(List.of(a1.getId()), Decision.APPROVE, "ok", hoEmp1.getId())).as("ordinary employee cannot decide their own case").isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> authority.decide(List.of(f.getId()), Decision.APPROVE, "wrong authority", hod.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> authority.decide(List.of(a1.getId()), Decision.RETAIN, "  ", hod.getId())).hasMessageContaining("REASON_REQUIRED");
        assertThatThrownBy(() -> authority.decide(List.of(a1.getId()), Decision.RETURN, "", hod.getId())).hasMessageContaining("REASON_REQUIRED");
        var r1 = authority.decide(List.of(a1.getId()), Decision.APPROVE, null, hod.getId());
        assertThat(r1.cycleStatus()).isEqualTo("PARTIALLY_DECIDED");
        authority.decide(List.of(a2.getId()), Decision.RETAIN, "Third instance this month", hod.getId());
        assertThat(status(c.getId())).as("the Regional Manager has not answered yet").isEqualTo(Status.PARTIALLY_DECIDED);
        assertThatThrownBy(() -> authority.decide(List.of(a1.getId()), Decision.RETAIN, "change of mind", hod.getId())).hasMessageContaining("NOT_PENDING");
        assertThatThrownBy(() -> jdbc.update("update late_condonation_records set decision_remark = 'rewritten' where id = ?", a1.getId())).hasMessageContaining("never rewritten");
        // return for clarification, HR answers, same authority decides
        authority.decide(List.of(f.getId()), Decision.RETURN, "Which device recorded the punch?", rm.getId());
        assertThat(status(c.getId())).isEqualTo(Status.PARTIALLY_DECIDED);
        assertThat(rec(c.getId(), fieldEmp, 3).getBatchId()).isEqualTo(f.getBatchId());
        cycles.clarify(f.getId(), "Field biometric unit FB-2, log attached", admin.getId());
        assertThat(cycles.resubmitClarified(c.getId(), admin.getId())).isEqualTo(1);
        assertThat(rec(c.getId(), fieldEmp, 3).getBatchId()).as("resubmitted to the SAME authority").isEqualTo(f.getBatchId());
        var last = authority.decide(List.of(f.getId()), Decision.APPROVE, "Verified", rm.getId());
        assertThat(last.cycleStatus()).isEqualTo("DECISION_COMPLETE");
        assertThatThrownBy(() -> jdbc.update("update late_condonation_records set decided_by_employee_id = ? where id = ?", fieldEmp.getId(), rec(c.getId(), fieldEmp, 3).getId())).hasMessageContaining("never rewritten");
    }

    @Test void aDesignatedHodMayDecideTheirOwnCase_asHodOnly_databaseAgrees() {
        Long own = penalty(hod, day(7));
        LateCondonationCycle c = toForwarded();
        var mine = rec(c.getId(), hod, 7);
        assertThat(mine.getBatchId()).isEqualTo(batchOf(c.getId(), hod).getId());
        var view = authority.batch(mine.getBatchId(), hod.getId()).employees().stream().filter(g -> g.employeeCode().equals(hod.getEmployeeCode())).findFirst().orElseThrow().cases().get(0);
        assertThat(view.selfCase()).isTrue(); assertThat(view.canDecide()).isTrue();
        authority.decide(List.of(mine.getId()), Decision.APPROVE, "Designated HoD's own case", hod.getId());
        assertThat(rec(c.getId(), hod, 7).getStatus()).isEqualTo(LateCondonationRecord.Status.APPROVED_FOR_CONDONATION); assertThat(own).isNotNull();
    }

    /** JCI rule: the CVO is a HoD for this governance - the CVO's own case is decided by the CVO (functional charge, not department name or person), through the DB self-decision rule for HoD batches. */
    @Test void theCvosOwnCaseIsDecidedByTheCvo_asADesignatedHoD_databaseAgrees() {
        Employee cvo = emp("LCV", headOffice); assign("CHIEF_VIGILANCE_OFFICER", cvo, null, null); balance(cvo, year);
        penalty(cvo, day(8));
        LateCondonationCycle c = toForwarded();
        var mine = rec(c.getId(), cvo, 8);
        LateCondonationBatch b = batchRepo.findById(mine.getBatchId()).orElseThrow();
        assertThat(b.getAuthorityEmployeeId()).isEqualTo(cvo.getId()); assertThat(b.getAuthorityType()).isEqualTo(LateCondonationBatch.Type.HOD);
        authority.decide(List.of(mine.getId()), Decision.APPROVE, "CVO's own case", cvo.getId());
        assertThat(rec(c.getId(), cvo, 8).getStatus()).isEqualTo(LateCondonationRecord.Status.APPROVED_FOR_CONDONATION);
        // ... and it is still only an authority decision: nothing is posted until HR compiles and posts
        assertThat(reversalsOf(rec(c.getId(), cvo, 8).getPenaltyLedgerEntryId())).isZero();
    }

    @Test void aRegionalManagersOwnCaseGoesToTheOperationsMarketingHoDThroughTheFunctionalRole_theRmCannotDecideIt() {
        Employee opsHead = emp("LCO", headOffice); balance(rm, year);
        penalty(rm, day(9));
        // no Operations / Marketing authority assigned -> nothing is forwarded (fail closed), the RM is never their own authority
        LateCondonationCycle c = open(); cycles.submit(c.getId(), maker.getId()); cycles.accept(c.getId(), admin.getId());
        assertThatThrownBy(() -> cycles.forward(c.getId(), admin.getId())).hasMessageContaining("AUTHORITY_NOT_CONFIGURED");
        assign("GM_OPERATIONS_MARKETING", opsHead, null, null);
        cycles.forward(c.getId(), admin.getId());
        var mine = rec(c.getId(), rm, 9);
        LateCondonationBatch b = batchRepo.findById(mine.getBatchId()).orElseThrow();
        assertThat(b.getAuthorityType()).isEqualTo(LateCondonationBatch.Type.HOD_OPERATIONS_MARKETING); assertThat(b.getAuthorityEmployeeId()).isEqualTo(opsHead.getId());
        assertThatThrownBy(() -> authority.decide(List.of(mine.getId()), Decision.APPROVE, "self", rm.getId())).isInstanceOf(AccessDeniedException.class);
        authority.decide(List.of(mine.getId()), Decision.APPROVE, "Approved by the HoD Operations/Marketing", opsHead.getId());
        assertThat(rec(c.getId(), rm, 9).getStatus()).isEqualTo(LateCondonationRecord.Status.APPROVED_FOR_CONDONATION);
    }

    /** CL first, then EL: an employee without CL is debited EL by the engine; the approved monthly reversal restores exactly that EL debit and nothing else. */
    @Test void anElPenaltyIsReversedByTheMonthlyPosting_theElBalanceIsRestored_theClBalanceIsUntouched() {
        Employee elOnly = emp("LCE", headOffice); LeaveType el = leaveTypes.findByCode("EL").orElseThrow();
        tx.executeWithoutResult(s -> balances.saveAndFlush(new LeaveBalance(elOnly, el, year, new BigDecimal("8"))));
        Long debit = penalty(elOnly, day(10));
        assertThat(count("select count(*) from leave_ledger_entries e join leave_types t on t.id = e.leave_type_id where e.id = ? and t.code = 'EL'", debit)).isEqualTo(1);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(elOnly.getId(), el.getId(), year).orElseThrow().getUsedDays()).isEqualByComparingTo("0.5");
        LateCondonationCycle c = toForwarded();
        authority.decide(List.of(rec(c.getId(), elOnly, 10).getId()), Decision.APPROVE, "Approve", hod.getId());
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(elOnly.getId(), el.getId(), year).orElseThrow().getUsedDays()).as("an authority decision never mutates the balance").isEqualByComparingTo("0.5");
        decideAll(c);
        cycles.compile(c.getId(), admin.getId()); cycles.post(c.getId(), admin.getId());
        assertThat(reversalsOf(debit)).isEqualTo(1);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(elOnly.getId(), el.getId(), year).orElseThrow().getUsedDays()).isEqualByComparingTo("0");
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(elOnly.getId(), cl.getId(), year)).isEmpty();
    }

    @Test void aPenaltyThatFellToLwpCannotBeApproved_itNeedsAPayrollCorrection() {
        Employee noBalance = emp("LCN", headOffice); Long lwp = penalty(noBalance, day(9));
        LateCondonationCycle c = toForwarded();
        var r = rec(c.getId(), noBalance, 9);
        assertThat(r.isRequiresPayrollCorrection()).isTrue(); assertThat(r.getLeaveTypeCode()).isEqualTo("LWP");
        assertThatThrownBy(() -> authority.decide(List.of(r.getId()), Decision.APPROVE, "ok", hod.getId())).hasMessageContaining("PAYROLL_CORRECTION_REQUIRED");
        authority.decide(List.of(r.getId()), Decision.RETAIN, "Payroll matter, retained", hod.getId());
        assertThat(reversalsOf(lwp)).isZero();
    }

    // ---- compile / post / close / register -----------------------------------------------------------------------------------

    private LateCondonationCycle decideAll(LateCondonationCycle c) {
        authority.decide(List.of(rec(c.getId(), hoEmp1, 2).getId()), Decision.APPROVE, "Verified with the attendance log", hod.getId());
        authority.decide(List.of(rec(c.getId(), hoEmp1, 5).getId()), Decision.RETAIN, "Repeated late arrival", hod.getId());
        authority.decide(List.of(rec(c.getId(), fieldEmp, 3).getId()), Decision.APPROVE, null, rm.getId());
        return cycleRepo.findById(c.getId()).orElseThrow();
    }

    @Test void hrPostsOnlyApprovedCases_originalDebitImmutable_reversalLinkedWithFullMetadata_recordCardReconciles() {
        LateCondonationCycle c = toForwarded();
        assertThatThrownBy(() -> cycles.post(c.getId(), admin.getId())).hasMessageContaining("INVALID_CYCLE_STATE");
        assertThatThrownBy(() -> cycles.compile(c.getId(), admin.getId())).hasMessageContaining("INVALID_CYCLE_STATE");
        decideAll(c);
        assertThat(status(c.getId())).isEqualTo(Status.DECISION_COMPLETE);
        assertThatThrownBy(() -> cycles.post(c.getId(), admin.getId())).hasMessageContaining("DECISIONS_NOT_COMPILED");
        assertThatThrownBy(() -> cycles.close(c.getId(), admin.getId())).hasMessageContaining("INVALID_CYCLE_STATE");
        cycles.compile(c.getId(), admin.getId());
        var result = cycles.post(c.getId(), admin.getId());
        assertThat(result.posted()).isEqualTo(2); assertThat(result.retained()).isEqualTo(1); assertThat(result.alreadyPosted()).isFalse();
        assertThat(reversalsOf(p1)).isEqualTo(1); assertThat(reversalsOf(pField)).isEqualTo(1); assertThat(reversalsOf(p2)).as("a retained penalty is never reversed").isZero();
        var row = jdbc.queryForMap("select delta_days, source, reversal_of_entry_id from leave_ledger_entries where id = ?", p1);
        assertThat((BigDecimal) row.get("delta_days")).isEqualByComparingTo("-0.5"); assertThat(row.get("source")).isEqualTo("AUTO_LATE_DEDUCTION"); assertThat(row.get("reversal_of_entry_id")).isNull();
        var e = ledger.findByEmployeeId(hoEmp1.getId()).stream().filter(x -> x.getReversalOf() != null && x.getReversalOf().getId().equals(p1)).findFirst().orElseThrow();
        assertThat(e.getDeltaDays()).isEqualByComparingTo("0.5"); assertThat(e.getSource()).isEqualTo(LeaveLedgerSource.ATTENDANCE_PENALTY_REFUND);
        assertThat(e.getActorEmployee().getId()).as("posted by HR").isEqualTo(admin.getId()); assertThat(e.getApproverEmployee().getId()).as("decided by the authority").isEqualTo(hod.getId());
        assertThat(e.getPreBalance()).isEqualByComparingTo("7"); assertThat(e.getPostBalance()).isEqualByComparingTo("7.5");
        assertThat(e.getSanctionReference()).startsWith("LATE-CONDONATION-MONTHLY/CASE-");
        assertThat(e.getDescription()).contains("Verified with the attendance log");
        // Record Card: debit + reversal, running balance reconciles, decided-by and posted-by distinguished
        var card = recordCard.get(hoEmp1.getId(), year).stream().filter(x -> x.leaveTypeCode().equals("CL")).findFirst().orElseThrow();
        List<LeaveRecordCardEntryResponse> lines = card.entries();
        assertThat(lines).extracting(LeaveRecordCardEntryResponse::transactionType).containsExactly("LATE_ATTENDANCE_DEDUCTION", "REVERSAL", "LATE_ATTENDANCE_DEDUCTION");
        assertThat(lines.get(1).sanctioningAuthority()).contains("Approved:").contains(name(hod)).contains("Posted by:").contains(name(admin));
        assertThat(card.closingBalance()).isEqualByComparingTo("7.5");
        BigDecimal ledgerSum = ledger.findByEmployeeId(hoEmp1.getId()).stream().filter(x -> x.getLeaveType().getId().equals(cl.getId())).map(LeaveLedgerEntry::getDeltaDays).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(card.closingBalance()).isEqualByComparingTo(card.openingBalance().add(ledgerSum));
        assertThat(cycleRepo.findById(c.getId()).orElseThrow().getStatus()).isEqualTo(Status.CONDONATION_POSTED);
    }

    @Test void repeatedPosting_doubleClickRetryOrSecondHrAdmin_leavesExactlyOneReversal() {
        LateCondonationCycle c = toForwarded(); decideAll(c); cycles.compile(c.getId(), admin.getId());
        var first = cycles.post(c.getId(), admin.getId());
        var again = cycles.post(c.getId(), admin.getId());
        var other = cycles.post(c.getId(), maker.getId());
        assertThat(first.alreadyPosted()).isFalse(); assertThat(again.alreadyPosted()).isTrue(); assertThat(other.alreadyPosted()).isTrue(); assertThat(again.posted()).isEqualTo(2);
        assertThat(reversalsOf(p1)).isEqualTo(1); assertThat(reversalsOf(pField)).isEqualTo(1);
    }

    @Test void concurrentPostingByTwoHrAdmins_postsEachApprovedCaseExactlyOnce() throws Exception {
        LateCondonationCycle c = toForwarded(); decideAll(c); cycles.compile(c.getId(), admin.getId());
        ExecutorService pool = Executors.newFixedThreadPool(2); CountDownLatch go = new CountDownLatch(1); List<Future<Object>> fs = new ArrayList<>();
        for (Employee who : List.of(admin, maker)) fs.add(pool.submit(() -> { go.await(); try { return cycles.post(c.getId(), who.getId()); } catch (Throwable t) { return t; } }));
        go.countDown(); List<Object> out = new ArrayList<>(); for (var f : fs) out.add(f.get(60, TimeUnit.SECONDS)); pool.shutdown();
        assertThat(out).allSatisfy(o -> assertThat(o).isInstanceOf(LateCondonationCycleService.PostResult.class));
        assertThat(out.stream().filter(o -> !((LateCondonationCycleService.PostResult) o).alreadyPosted()).count()).isEqualTo(1);
        assertThat(reversalsOf(p1)).isEqualTo(1); assertThat(reversalsOf(pField)).isEqualTo(1);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(hoEmp1.getId(), cl.getId(), year).orElseThrow().getUsedDays()).isEqualByComparingTo("0.5");
    }

    @Test void aRegularizationRacingTheMonthlyPosting_neverDoublePosts_theCaseIsRecordedAsAlreadyReversed() {
        LateCondonationCycle c = toForwarded(); decideAll(c); cycles.compile(c.getId(), admin.getId());
        tx.executeWithoutResult(s -> reversals.reverse(p1, LatePenaltyReversalService.Origin.REGULARIZATION, hod, hod, null, "Regularization approved first"));
        var result = cycles.post(c.getId(), admin.getId());
        assertThat(result.posted()).isEqualTo(1); assertThat(result.notPostedAlreadyReversed()).isEqualTo(1);
        assertThat(reversalsOf(p1)).isEqualTo(1);
        assertThat(rec(c.getId(), hoEmp1, 2).getStatus()).isEqualTo(LateCondonationRecord.Status.NOT_POSTED_ALREADY_REVERSED);
        cycles.close(c.getId(), admin.getId());
        assertThat(status(c.getId())).isEqualTo(Status.CLOSED);
    }

    @Test void cycleClosesOnlyWhenPostedAndResolved_registerReconcilesAndExports_auditTrailIsComplete() {
        LateCondonationCycle c = toForwarded();
        assertThatThrownBy(() -> cycles.close(c.getId(), admin.getId())).hasMessageContaining("INVALID_CYCLE_STATE");
        decideAll(c); cycles.compile(c.getId(), admin.getId()); cycles.post(c.getId(), admin.getId());
        cycles.close(c.getId(), admin.getId());
        assertThat(status(c.getId())).isEqualTo(Status.CLOSED);
        var summary = reports.summary(c.getId());
        assertThat(summary.totalRecords()).isEqualTo(3); assertThat(summary.employeesAffected()).isEqualTo(2); assertThat(summary.authorityBatches()).isEqualTo(2); assertThat(summary.authorityBatchesCompleted()).isEqualTo(2);
        assertThat(summary.approvedForCondonation()).isEqualTo(2); assertThat(summary.penaltyRetained()).isEqualTo(1); assertThat(summary.posted()).isEqualTo(2); assertThat(summary.pendingDecision()).isZero();
        assertThat(summary.grossDeductionDays()).isEqualByComparingTo("1.5"); assertThat(summary.restoredDays()).isEqualByComparingTo("1.0"); assertThat(summary.payrollBlockingPolicyIntroduced()).isFalse();
        assertThat(summary.byAuthority()).hasSize(2);
        var reg = reports.register(c.getId(), admin.getId(), true);
        assertThat(reg.organisation()).isEqualTo("The Jute Corporation of India Limited"); assertThat(reg.title()).isEqualTo("Monthly Late Attendance & Condonation Register");
        assertThat(reg.periodLabel()).isEqualTo(LateCondonationReportService.periodLabel(periodStart, periodEnd)); assertThat(reg.rows()).hasSize(3);
        assertThat(reg.rows().stream().filter(r -> "Approved for condonation".equals(r.get("Decision"))).count()).isEqualTo(summary.approvedForCondonation());
        assertThat(reg.rows().stream().filter(r -> r.get("Reversal Reference") != null).count()).isEqualTo(summary.posted());
        assertThat(reg.rows().get(0).keySet()).contains("Employee Code", "Original Ledger Reference", "Prepared By", "HR Reviewed By", "Competent Authority", "Authority Type", "Condonation Posted By", "Reversal Amount", "Final Status");
        byte[] xlsx = reports.export(c.getId(), "xlsx", admin.getId());
        assertThat(xlsx).hasSizeGreaterThan(100); assertThat(new String(xlsx, 0, 2)).isEqualTo("PK");
        assertThat(reports.export(c.getId(), "pdf", admin.getId())).hasSizeGreaterThan(100);
        assertThat(jdbc.queryForList("select distinct event_type from late_condonation_events where cycle_id = ?", String.class, c.getId())).contains("CYCLE_OPENED", "CYCLE_POPULATED", "SUBMITTED_BY_MAKER",
                "ACCEPTED_BY_HR_ADMIN", "AUTHORITY_RESOLVED", "FORWARDED_TO_AUTHORITIES", "AUTHORITY_DECISION", "DECISIONS_COMPLETE", "DECISIONS_COMPILED", "REVERSAL_POSTED", "CONDONATIONS_POSTED", "CYCLE_CLOSED", "REGISTER_GENERATED");
        assertThatThrownBy(() -> jdbc.update("delete from late_condonation_events where cycle_id = ?", c.getId())).hasMessageContaining("append-only");
    }

    // ---- legacy request path / administrative correction ------------------------------------------------------------------------

    @Test void legacyEmployeeRequestCannotBypassOrCompeteWithTheMonthlyWorkflow() {
        toForwarded();
        assertThatThrownBy(() -> legacy.requestCondonation(hoEmp1.getId(), day(2), "Bus breakdown", hoEmp1.getId(), false)).hasMessageContaining("HANDLED_BY_MONTHLY_CYCLE");
    }

    /** The administrative correction (ATTENDANCE_CL_PENALTY_REVERSE) is not a side door around Maker -> HR Admin -> authority -> HR posting. */
    @Test void administrativeCorrectionCannotReverseAPenaltyOfAV115GovernedPeriod_noReversal_noBalanceChange_penaltyStaysEffective() {
        LateCondonationCycle c = toForwarded();
        var usedBefore = balances.findByEmployeeIdAndLeaveTypeIdAndYear(hoEmp1.getId(), cl.getId(), year).orElseThrow().getUsedDays();
        int ledgerBefore = count("select count(*) from leave_ledger_entries where employee_id = ?", hoEmp1.getId());
        // while the case is only forwarded, once the authority RETAINED it, and after it was approved but not yet posted: always rejected
        assertThatThrownBy(() -> legacy.administrativeCorrection(p2, "Biometric clock was fast on this day", admin.getId())).hasMessageContaining("HANDLED_BY_MONTHLY_CYCLE");
        authority.decide(List.of(rec(c.getId(), hoEmp1, 2).getId()), Decision.RETAIN, "retained", hod.getId());
        assertThatThrownBy(() -> legacy.administrativeCorrection(p1, "Override the authority", admin.getId())).hasMessageContaining("HANDLED_BY_MONTHLY_CYCLE");
        authority.decide(List.of(rec(c.getId(), hoEmp1, 5).getId()), Decision.APPROVE, "Approve", hod.getId());
        assertThatThrownBy(() -> legacy.administrativeCorrection(p2, "Post it myself", admin.getId())).hasMessageContaining("HANDLED_BY_MONTHLY_CYCLE");
        assertThat(reversalsOf(p1)).isZero(); assertThat(reversalsOf(p2)).isZero();
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(hoEmp1.getId(), cl.getId(), year).orElseThrow().getUsedDays()).isEqualByComparingTo(usedBefore);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id = ?", hoEmp1.getId())).isEqualTo(ledgerBefore);
        assertThat(count("select count(*) from late_penalty_reversal_requests where original_ledger_entry_id in (?, ?)", p1, p2)).isZero();
        // the monthly workflow itself is unaffected and still posts the approved case exactly once, through the proper route
        authority.decide(List.of(rec(c.getId(), fieldEmp, 3).getId()), Decision.RETAIN, "retained", rm.getId());
        cycles.compile(c.getId(), admin.getId());
        var res = cycles.post(c.getId(), admin.getId());
        assertThat(res.posted()).isEqualTo(1); assertThat(reversalsOf(p2)).isEqualTo(1); assertThat(reversalsOf(p1)).isZero();
    }

    /** A penalty of a period the monthly governance does not cover (no cycle exists for it) keeps the existing administrative-correction behaviour. */
    @Test void administrativeCorrectionStillWorksForAHistoricalPenaltyOutsideAnyMonthlyCycle() {
        LocalDate hist = day(-60);
        for (int guard = 0; guard < 24 && count("select count(*) from late_condonation_cycles where period_start <= ? and period_end >= ?", java.sql.Date.valueOf(hist), java.sql.Date.valueOf(hist)) > 0; guard++) hist = hist.minusDays(31);
        assertThat(count("select count(*) from late_condonation_cycles where period_start <= ? and period_end >= ?", java.sql.Date.valueOf(hist), java.sql.Date.valueOf(hist))).as("a period with no cycle").isZero();
        if (hist.getYear() != year) balance(hoEmp2, hist.getYear());
        Long historical = penalty(hoEmp2, hist);
        var r = legacy.administrativeCorrection(historical, "Biometric clock was fast on this day", admin.getId());
        assertThat(reversalsOf(historical)).isEqualTo(1);
        assertThat(r.getStatus()).isEqualTo(LatePenaltyReversalRequest.Status.APPROVED);
        // still single-shot and still not self-service
        assertThatThrownBy(() -> legacy.administrativeCorrection(historical, "Second attempt at the same", admin.getId())).hasMessageContaining("PENALTY_ALREADY_REVERSED");
        Long own = penalty(admin, hist.plusDays(1));
        assertThatThrownBy(() -> legacy.administrativeCorrection(own, "Correcting my own penalty", admin.getId())).hasMessageContaining("SELF_APPROVAL_FORBIDDEN");
    }

    @Test void employeeSeesTheMonthlyStatusWithoutHavingRequestedAnything() {
        LateCondonationCycle c = toForwarded();
        var mine = legacy.mine(hoEmp1.getId(), day(0), day(10));
        assertThat(mine).hasSize(2).allSatisfy(r -> { assertThat(r.monthlyStatus()).isEqualTo("FORWARDED_FOR_AUTHORITY_DECISION"); assertThat(r.canRequest()).isFalse(); assertThat(r.monthlyAuthority()).isEqualTo(name(hod)); });
        decideAll(c); cycles.compile(c.getId(), admin.getId()); cycles.post(c.getId(), admin.getId());
        var after = legacy.mine(hoEmp1.getId(), day(0), day(10));
        assertThat(after.stream().map(r -> r.monthlyStatus()).toList()).containsExactlyInAnyOrder("CONDONATION_POSTED", "PENALTY_RETAINED");
        assertThat(legacy.mine(fieldEmp.getId(), day(0), day(10))).hasSize(1);   // never another employee's records
    }
}
