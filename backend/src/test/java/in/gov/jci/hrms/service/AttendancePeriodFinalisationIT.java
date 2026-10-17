package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.AttendanceRegularizationRequest;
import in.gov.jci.hrms.dto.OfflinePunchSync;
import in.gov.jci.hrms.dto.RegularizationDecisionRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.AttendancePeriodBlockedException;
import in.gov.jci.hrms.exception.AttendancePeriodNotFinalisedException;
import in.gov.jci.hrms.repository.HolidayRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Attendance -> Leave -> Payroll boundary end to end on a disposable PostgreSQL (synthetic employees, leaves, punches, periods - nothing genuine): unresolved days block
 * finalisation, the snapshot is immutable and is the ONLY thing Payroll can read (fail-closed otherwise), a late change raises ONE canonical correction, a consumed period cannot be
 * reopened, reopen is maker-checker with the old snapshot retained, leaves crossing the 25th/26th are split date-by-date, and a separated employee gets no manufactured absence.
 * Every scenario uses its own far-past payroll period so the scenarios cannot interfere.
 */
@SpringBootTest
class AttendancePeriodFinalisationIT extends LeavePolicyFixture {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired AttendancePeriodService periods; @Autowired PayrollAttendanceGateway gateway; @Autowired PunchSubmissionService submission; @Autowired AttendancePolicyService policyService;
    @Autowired AttendanceRegularizationService regularization; @Autowired AttendanceRecomputeService recompute; @Autowired OfflinePunchSyncService sync;
    @Autowired PayrollComputationService payroll; @Autowired HolidayRepository holidays; @Autowired AttendanceCorrectionService corrections;

    // ---- helpers -------------------------------------------------------------------------------------------------------------------------------------

    private static Instant ist(LocalDate d, int h, int m) { return d.atTime(h, m).atZone(IST).toInstant(); }

    private static List<LocalDate> weekdays(PayrollAttendancePeriod p) {
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate d = p.start(); !d.isAfter(p.end()); d = d.plusDays(1)) if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) out.add(d);
        return out;
    }

    private void punch(Employee e, LocalDate date, int h, int m, PunchType type) {
        var outcome = submission.submit(e.getId(), new in.gov.jci.hrms.dto.PunchSubmission(UUID.randomUUID(), ist(date, h, m), type, new BigDecimal("28.6139"), new BigDecimal("77.2090"),
                new BigDecimal("5"), null, null, null, 330, null), true, policyService.current());
        assertThat(outcome.status().name()).isIn("ACCEPTED");
    }

    private void fullDay(Employee e, LocalDate d) { punch(e, d, 9, 30, PunchType.IN); punch(e, d, 18, 20, PunchType.OUT); }

    private void approvedLeave(Employee e, String typeCode, LocalDate start, LocalDate end, BigDecimal totalDays, String pay) {
        tx.executeWithoutResult(s -> {
            LeaveApplication a = new LeaveApplication(e, type(typeCode), start, end, totalDays, "attendance boundary test");
            a.setStatus(LeaveApplicationStatus.APPROVED);
            a.setWorkflowStage(LeaveWorkflowStage.SANCTIONED);
            a.applyPolicy(null, null, "NON_DEBIT", pay);
            applications.saveAndFlush(a);
        });
    }

    private BigDecimal sum(String column, Long employeeId, Long finalisationId) {
        return jdbc.queryForObject("select coalesce(sum(" + column + "),0) from attendance_period_snapshot_days where employee_id = ? and finalisation_id = ?", BigDecimal.class, employeeId, finalisationId);
    }

    // ---- 1. blocked -> resolved -> finalised; immutable; fail-closed; late change; consumed --------------------------------------------------------

    @Test void unresolvedDaysBlock_finalisePublishesImmutableSnapshot_payrollReadsOnlyIt_lateChangeRaisesOneCorrection_consumedPeriodCannotReopen() {
        PayrollAttendancePeriod p = PayrollAttendancePeriod.of(2019, 3);           // 26-Feb-2019 .. 25-Mar-2019
        assertThat(p.start()).isEqualTo(LocalDate.of(2019, 2, 26)); assertThat(p.end()).isEqualTo(LocalDate.of(2019, 3, 25)); assertThat(p.days()).isEqualTo(28);
        Employee e1 = regular("FN1", Gender.MALE); Employee decider = regular("FN2", Gender.FEMALE);
        List<LocalDate> w = weekdays(p);
        LocalDate missed = w.get(0), present = w.get(1), paidLeave = w.get(2), unpaidLeave = w.get(3), halfPayLeave = w.get(4);

        punch(e1, missed, 9, 30, PunchType.IN);                                     // IN only: the OUT never arrived
        fullDay(e1, present);
        approvedLeave(e1, "CL", paidLeave, paidLeave, BigDecimal.ONE, "PAID");
        approvedLeave(e1, "LWP", unpaidLeave, unpaidLeave, BigDecimal.ONE, "UNPAID");
        approvedLeave(e1, "HPL", halfPayLeave, halfPayLeave, BigDecimal.ONE, "HALF_PAY");

        // fail-closed BEFORE finalisation: neither Payroll path can obtain attendance
        assertThatThrownBy(() -> gateway.figures(e1.getId(), p.start(), p.end())).isInstanceOf(AttendancePeriodNotFinalisedException.class).hasMessageContaining("ATTENDANCE_PERIOD_NOT_FINALISED");
        assertThatThrownBy(() -> payroll.computeLopDays(e1.getId(), p.start(), p.end())).hasMessageContaining("ATTENDANCE_PERIOD_NOT_FINALISED");

        // an incomplete punch with no approved leave and no regularization request resolves to ABSENT - never fabricated into a complete day, but also a day the
        // engine CAN positively resolve (as an unpaid absence) on its own, so it does not by itself block finalisation
        var preReg = periods.prepare(2019, 3, decider.getId());
        assertThat(preReg.ready()).as(preReg.exceptions().toString()).isTrue();
        assertThat(jdbc.queryForObject("select detail_status from daily_attendance where employee_id = ? and attendance_date = ?", String.class, e1.getId(), java.sql.Date.valueOf(missed))).isEqualTo("ABSENT");

        // regularization requested -> the day becomes genuinely unresolved (REGULARIZATION_PENDING) until HR decides it, and THAT blocks finalisation, with the exact exception reported
        var reg = regularization.submit(new AttendanceRegularizationRequest(e1.getId(), missed, RegularizationReasonCode.FORGOT_PUNCH, "forgot the OUT punch", ist(missed, 9, 30), ist(missed, 18, 20)), e1.getId(), false);
        jdbc.update("update attendance_regularization_applications set designated_approver_id = ? where id = ?", decider.getId(), reg.id());
        var assessment = periods.prepare(2019, 3, decider.getId());
        assertThat(assessment.ready()).isFalse();
        assertThat(assessment.exceptions()).anyMatch(x -> x.employeeCode().equals(e1.getEmployeeCode()) && x.date().equals(missed) && x.code().equals("REGULARIZATION_PENDING"));
        assertThatThrownBy(() -> periods.finalise(2019, 3, decider.getId(), "hr-checker")).isInstanceOf(AttendancePeriodBlockedException.class).hasMessageContaining("REGULARIZATION_PENDING");
        assertThat(count("select count(*) from attendance_period_finalisations where cycle_year = 2019 and cycle_month = 3")).isZero();

        // rejected -> the absence stands (unpaid), resolved
        regularization.approve(reg.id(), new RegularizationDecisionRequest(false, "OUT punch cannot be verified"), decider.getId());
        assertThat(periods.prepare(2019, 3, decider.getId()).ready()).as(periods.prepare(2019, 3, decider.getId()).exceptions().toString()).isTrue();

        // finalise: version 1, immutable snapshot, cutoff frozen, audited
        var status = periods.finalise(2019, 3, decider.getId(), "hr-checker");
        assertThat(status.finalised()).isTrue(); assertThat(status.version()).isEqualTo(1);
        assertThat(count("select count(*) from attendance_payroll_cutoff where cutoff_year = 2019 and cutoff_month = 3 and is_frozen")).isEqualTo(1);
        assertThat(count("select count(*) from attendance_audit_events where event_type = 'PERIOD_FINALISED' and reference_id = ?", p.label())).isEqualTo(1);
        assertThatThrownBy(() -> periods.finalise(2019, 3, decider.getId(), "hr-checker")).hasMessageContaining("ATTENDANCE_PERIOD_ALREADY_FINALISED");

        long weekend = 28 - w.size();
        BigDecimal expectedPayable = BigDecimal.valueOf(weekend + 2);                 // weekly offs + the present day + the paid-leave day
        var f = gateway.figures(e1.getId(), p.start(), p.end());
        assertThat(f.days()).isEqualTo(28);
        assertThat(f.payableDays()).isEqualByComparingTo(expectedPayable);
        assertThat(f.paidAbsenceDays()).isEqualByComparingTo("1");                     // sanctioned paid leave only
        assertThat(f.halfPayDays()).isEqualByComparingTo("1");                        // Leave's HALF_PAY carried, not converted to money or to payable
        assertThat(f.unpaidDays()).isEqualByComparingTo(BigDecimal.valueOf(28).subtract(expectedPayable).subtract(BigDecimal.ONE));
        assertThat(payroll.computeLopDays(e1.getId(), p.start(), p.end())).isEqualByComparingTo(f.unpaidDays());
        assertThat(gateway.figures(e1.getId(), p.start().plusDays(3), p.end().minusDays(3)).days()).isEqualTo(22);   // a sub-range (mid-month slice) is served from the same snapshot
        assertThat(count("select count(*) from attendance_period_snapshot_days where finalisation_id = ? and employee_id = ?", status.finalisationId(), e1.getId())).isEqualTo(28);

        // the snapshot is immutable in the database itself
        assertThatThrownBy(() -> jdbc.update("update attendance_period_snapshot_days set unpaid_days = 0 where finalisation_id = ? and employee_id = ?", status.finalisationId(), e1.getId())).hasMessageContaining("SNAPSHOT_IMMUTABLE");
        assertThatThrownBy(() -> jdbc.update("delete from attendance_period_snapshot_days where finalisation_id = ?", status.finalisationId())).hasMessageContaining("SNAPSHOT_IMMUTABLE");

        // a late offline OUT punch for the missed day arrives AFTER finalisation: accepted as evidence, snapshot untouched, ONE canonical correction requirement
        BigDecimal unpaidBefore = sum("unpaid_days", e1.getId(), status.finalisationId());
        var batch = new OfflinePunchSync.BatchRequest(List.of(new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(missed, 18, 20), PunchType.OUT, new BigDecimal("28.6139"),
                new BigDecimal("77.2090"), new BigDecimal("5"), null, null, 330, null)));
        var synced = sync.sync(e1.getId(), batch);
        assertThat(synced.accepted()).isEqualTo(1);
        assertThat(synced.results().get(0).attendanceDate()).isEqualTo(missed);
        assertThat(sum("unpaid_days", e1.getId(), status.finalisationId())).isEqualByComparingTo(unpaidBefore);
        assertThat(count("select count(*) from attendance_correction_requirements where finalisation_id = ? and employee_id = ? and attendance_date = ?", status.finalisationId(), e1.getId(), java.sql.Date.valueOf(missed))).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from attendance_correction_requirements where employee_id = ? and attendance_date = ?", String.class, e1.getId(), java.sql.Date.valueOf(missed))).isEqualTo("ADJUSTMENT_REQUIRED");
        recompute.recompute(e1.getId(), missed, missed, "LEAVE_CANCELLED");   // a second, different trigger for the same day appends to the SAME requirement
        assertThat(count("select count(*) from attendance_correction_requirements where finalisation_id = ? and employee_id = ? and attendance_date = ?", status.finalisationId(), e1.getId(), java.sql.Date.valueOf(missed))).isEqualTo(1);
        assertThat(jdbc.queryForObject("select reasons from attendance_correction_requirements where employee_id = ? and attendance_date = ?", String.class, e1.getId(), java.sql.Date.valueOf(missed))).contains("LATE_PUNCH");

        // Payroll consumes the snapshot: the open requirement becomes PAYROLL_CORRECTION_REQUIRED and the period can no longer be reopened
        gateway.markConsumed(2019, 3, "TEST-RUN");
        assertThat(jdbc.queryForObject("select status from attendance_correction_requirements where employee_id = ? and attendance_date = ?", String.class, e1.getId(), java.sql.Date.valueOf(missed))).isEqualTo("PAYROLL_CORRECTION_REQUIRED");
        assertThatThrownBy(() -> periods.requestReopen(2019, 3, decider.getId(), "we want to change something")).hasMessageContaining("PAYROLL_ALREADY_CONSUMED");
        assertThat(gateway.openAdjustments(e1.getId(), 2019, 3)).hasSize(1);
        // an approved-then-cancelled leave after consumption: the canonical requirement, never a rewrite
        int raised = corrections.raiseForLeaveChange(e1.getId(), paidLeave, paidLeave, "LEAVE_CANCELLED");
        assertThat(raised).isGreaterThanOrEqualTo(1);
        assertThat(sum("payable_days", e1.getId(), status.finalisationId())).isEqualByComparingTo(expectedPayable);
    }

    // ---- 2. reopen is maker-checker, keeps the old snapshot, re-finalisation is versioned; concurrency ---------------------------------------------

    @Test void reopenIsMakerChecker_oldSnapshotRetained_refinalisationVersioned_concurrentFinaliseAndReopenAreSerialised() throws Exception {
        PayrollAttendancePeriod p = PayrollAttendancePeriod.of(2019, 4);
        Employee e = regular("RO1", Gender.MALE); Employee maker = regular("RO2", Gender.FEMALE); Employee checker = regular("RO3", Gender.MALE);
        LocalDate day = weekdays(p).get(2);
        fullDay(e, day);

        // two simultaneous finalisations: exactly one wins
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Callable<String>> calls = List.of(() -> race(() -> periods.finalise(2019, 4, checker.getId(), "c1")), () -> race(() -> periods.finalise(2019, 4, checker.getId(), "c2")));
        List<String> results = new ArrayList<>(); for (Future<String> r : pool.invokeAll(calls)) results.add(r.get());
        assertThat(results.stream().filter("OK"::equals)).as(results.toString()).hasSize(1);
        assertThat(count("select count(*) from attendance_period_finalisations where cycle_year = 2019 and cycle_month = 4 and status = 'FINALISED'")).isEqualTo(1);
        var v1 = periods.status(2019, 4); assertThat(v1.version()).isEqualTo(1);
        long v1Rows = count("select count(*) from attendance_period_snapshot_days where finalisation_id = ?", v1.finalisationId());

        // a punch after finalisation raises an ADJUSTMENT_REQUIRED requirement against v1 (period not consumed)
        LocalDate other = weekdays(p).get(4);
        var late = sync.sync(e.getId(), new OfflinePunchSync.BatchRequest(List.of(
                new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(other, 9, 30), PunchType.IN, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), null, null, 330, null),
                new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(other, 18, 20), PunchType.OUT, new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), null, null, 331, null))));
        assertThat(late.accepted()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select status from attendance_correction_requirements where employee_id = ? and attendance_date = ?", String.class, e.getId(), java.sql.Date.valueOf(other))).isEqualTo("ADJUSTMENT_REQUIRED");

        // reopen: the employee cannot; the requester cannot decide; a reason is mandatory; a different checker approves once
        assertThatThrownBy(() -> periods.requestReopen(2019, 4, maker.getId(), "short")).hasMessageContaining("REOPEN_REASON_REQUIRED");
        long requestId = periods.requestReopen(2019, 4, maker.getId(), "late punches must be included before payroll");
        assertThatThrownBy(() -> periods.requestReopen(2019, 4, checker.getId(), "another request while one is pending")).hasMessageContaining("REOPEN_ALREADY_REQUESTED");
        assertThatThrownBy(() -> periods.decideReopen(requestId, true, maker.getId(), "self")).isInstanceOf(AccessDeniedException.class).hasMessageContaining("MAKER_CHECKER_VIOLATION");
        assertThatThrownBy(() -> jdbc.update("update attendance_period_reopen_requests set status='APPROVED', decided_by_employee_id = requested_by_employee_id, decided_at = now() where id = ?", requestId)).hasMessageContaining("ck_aprr_maker_checker");
        List<Callable<String>> approvals = List.of(() -> race(() -> periods.decideReopen(requestId, true, checker.getId(), "approved")), () -> race(() -> periods.decideReopen(requestId, true, checker.getId(), "approved")));
        results.clear(); for (Future<String> r : pool.invokeAll(approvals)) results.add(r.get());
        pool.shutdown();
        assertThat(results.stream().filter("OK"::equals)).as("reopen approved exactly once: " + results).hasSize(1);
        assertThat(periods.status(2019, 4).finalised()).isFalse();
        assertThat(periods.status(2019, 4).supersededVersions()).isEqualTo(1);
        assertThat(count("select count(*) from attendance_period_snapshot_days where finalisation_id = ?", v1.finalisationId())).as("old snapshot retained").isEqualTo(v1Rows);
        assertThat(count("select count(*) from attendance_payroll_cutoff where cutoff_year = 2019 and cutoff_month = 4 and is_frozen")).isZero();
        assertThatThrownBy(() -> gateway.figures(e.getId(), p.start(), p.end())).hasMessageContaining("ATTENDANCE_PERIOD_NOT_FINALISED");

        // re-finalise: version 2 linked to version 1; the superseded correction is resolved; the new snapshot now contains the late punches
        var v2 = periods.finalise(2019, 4, checker.getId(), "c3");
        assertThat(v2.version()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select supersedes_id from attendance_period_finalisations where id = ?", Long.class, v2.finalisationId())).isEqualTo(v1.finalisationId());
        assertThat(jdbc.queryForObject("select status from attendance_correction_requirements where employee_id = ? and attendance_date = ?", String.class, e.getId(), java.sql.Date.valueOf(other))).isEqualTo("RESOLVED_BY_REFINALISATION");
        assertThat(jdbc.queryForObject("select payable_days from attendance_period_snapshot_days where finalisation_id = ? and employee_id = ? and attendance_date = ?", BigDecimal.class, v2.finalisationId(), e.getId(), java.sql.Date.valueOf(other))).isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("select payable_days from attendance_period_snapshot_days where finalisation_id = ? and employee_id = ? and attendance_date = ?", BigDecimal.class, v1.finalisationId(), e.getId(), java.sql.Date.valueOf(other))).isEqualByComparingTo("0");
        assertThat(count("select count(*) from attendance_audit_events where event_type in ('PERIOD_REOPEN_REQUESTED','PERIOD_REOPENED','PERIOD_REFINALISED') and reference_id = ?", p.label())).isEqualTo(3);
    }

    private String race(Runnable r) { try { r.run(); return "OK"; } catch (RuntimeException e) { return e.getClass().getSimpleName() + ":" + e.getMessage(); } }

    // ---- 3. the 25th / 26th boundary, holiday, separated employee ------------------------------------------------------------------------------------

    @Test void leaveCrossingThe25th26th_isSplitDateByDate_holidayPaid_separatedEmployeeGetsNoManufacturedAbsence() {
        PayrollAttendancePeriod may = PayrollAttendancePeriod.of(2019, 5);            // 26-Apr-2019 .. 25-May-2019
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2019, 5, 25))).isEqualTo(may);
        assertThat(PayrollAttendancePeriod.containing(LocalDate.of(2019, 5, 26))).isEqualTo(PayrollAttendancePeriod.of(2019, 6));
        assertThat(PayrollAttendancePeriod.overlapping(LocalDate.of(2019, 5, 22), LocalDate.of(2019, 5, 28))).extracting(PayrollAttendancePeriod::cycleMonth).containsExactly(5, 6);

        Employee crossing = regular("BD1", Gender.MALE); Employee separated = regular("BD2", Gender.FEMALE); Employee holidayEmp = regular("BD3", Gender.MALE); Employee checker = regular("BD4", Gender.MALE);
        // 22-May..28-May-2019, full calendar span counted by Leave (7 days): 22-25 belong to May, 26-28 to June
        approvedLeave(crossing, "CL", LocalDate.of(2019, 5, 22), LocalDate.of(2019, 5, 28), BigDecimal.valueOf(7), "PAID");
        // an offline punch CAPTURED on the 25th stays in the earlier period even though it is synced now (long after the 26th)
        var synced = sync.sync(holidayEmp.getId(), new OfflinePunchSync.BatchRequest(List.of(new OfflinePunchSync.Event(UUID.randomUUID().toString(), ist(LocalDate.of(2019, 5, 25), 18, 0), PunchType.IN,
                new BigDecimal("28.6139"), new BigDecimal("77.2090"), new BigDecimal("5"), null, 1L, 330, null))));
        assertThat(synced.results().get(0).attendanceDate()).isEqualTo(LocalDate.of(2019, 5, 25));
        assertThat(PayrollAttendancePeriod.containing(synced.results().get(0).attendanceDate())).isEqualTo(may);
        // a gazetted holiday on Tue 14-May-2019
        holidays.saveAndFlush(new Holiday(LocalDate.of(2019, 5, 14), "Boundary test holiday", HolidayType.GAZETTED));
        // separation: the release order fixes 10-May-2019 as the last day
        jdbc.update("insert into exit_clearance_requests (employee_id, separation_type, target_release_date, status, release_order_ref_no, release_order_date) values (?, 'RESIGNATION', date '2019-05-10', 'RELEASE_ORDER_ISSUED', 'RO-TEST', date '2019-05-01')", separated.getId());

        // the lone IN punch of the 25th leaves that day a missed punch for holidayEmp - resolve it by punching OUT so the period can finalise
        punch(holidayEmp, LocalDate.of(2019, 5, 25), 19, 0, PunchType.OUT);
        var status = periods.finalise(2019, 5, checker.getId(), "hr-checker");
        assertThat(status.finalised()).isTrue();

        var f = gateway.figures(crossing.getId(), LocalDate.of(2019, 5, 22), LocalDate.of(2019, 5, 25));
        assertThat(f.paidAbsenceDays()).isEqualByComparingTo("4");                                // 22,23,24,25 May only - date-level split
        assertThatThrownBy(() -> gateway.figures(crossing.getId(), LocalDate.of(2019, 5, 24), LocalDate.of(2019, 5, 28))).hasMessageContaining("ATTENDANCE_PERIOD_NOT_FINALISED"); // June is another period
        recompute.recompute(crossing.getId(), LocalDate.of(2019, 5, 26), LocalDate.of(2019, 5, 28), "TEST");
        assertThat(count("select count(*) from daily_attendance where employee_id = ? and attendance_date between date '2019-05-26' and date '2019-05-28' and detail_status = 'ON_LEAVE'", crossing.getId())).as("26-28 May are evaluated as leave, but belong to June's period").isEqualTo(3);
        assertThat(count("select count(*) from daily_attendance where employee_id = ? and attendance_date = date '2019-05-26' and finalised_version is not null", crossing.getId())).isZero();

        assertThat(jdbc.queryForObject("select day_class from attendance_period_snapshot_days where finalisation_id = ? and employee_id = ? and attendance_date = date '2019-05-14'", String.class, status.finalisationId(), holidayEmp.getId())).isEqualTo("HOLIDAY");
        assertThat(jdbc.queryForObject("select payable_days from attendance_period_snapshot_days where finalisation_id = ? and employee_id = ? and attendance_date = date '2019-05-14'", BigDecimal.class, status.finalisationId(), holidayEmp.getId())).isEqualByComparingTo("1");

        var sep = gateway.figures(separated.getId(), LocalDate.of(2019, 5, 11), LocalDate.of(2019, 5, 25));
        assertThat(sep.unpaidDays()).as("no absence is manufactured after separation").isEqualByComparingTo("0");
        assertThat(sep.payableDays()).isEqualByComparingTo("0");
        assertThat(count("select count(*) from attendance_period_snapshot_days where finalisation_id = ? and employee_id = ? and day_class = 'NOT_EMPLOYED'", status.finalisationId(), separated.getId())).isEqualTo(15);
        assertThat(gateway.figures(separated.getId(), LocalDate.of(2019, 4, 26), LocalDate.of(2019, 5, 10)).days()).isEqualTo(15);
    }
}
