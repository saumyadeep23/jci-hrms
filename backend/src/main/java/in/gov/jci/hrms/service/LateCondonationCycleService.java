package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.entity.LateCondonationCycle.Status;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

import static in.gov.jci.hrms.entity.LateCondonationRecord.Status.*;

/**
 * Monthly late-attendance condonation cycle (final JCI governance workflow). Every state change is backend controlled and serialises on the cycle row lock:
 * OPEN -> SUBMITTED_TO_HR_ADMIN -> (RETURNED_TO_MAKER -> ...) -> READY_FOR_AUTHORITY -> FORWARDED_TO_AUTHORITIES -> PARTIALLY_DECIDED -> DECISION_COMPLETE
 * -> (compiled) -> CONDONATION_POSTED -> CLOSED. The cycle only CONSUMES the automatic penalties already posted by the Attendance engine for the payroll
 * attendance period (26th -> 25th, from PayrollComputationService.deriveCycleDates); it never recalculates lateness, never alters a debit and never touches a
 * balance - posting delegates to the accepted central LatePenaltyReversalService.
 */
@Service
public class LateCondonationCycleService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final int MIN_TEXT = 5;
    private static final Set<LateCondonationRecord.Status> UNRESOLVED = EnumSet.of(PENDING_DECISION, RETURNED_FOR_CLARIFICATION, CLARIFICATION_PROVIDED, PREPARED);

    public record RoutePreview(Long recordId, String employeeCode, String employeeName, String department, String posting, String authorityType, String authorityCode,
                               String authorityName, String authorityRole, String rule, String scope, String errorCode, String error) { }
    public record PostResult(Long cycleId, int posted, int notPostedAlreadyReversed, int retained, boolean alreadyPosted) { }

    private final LateCondonationCycleRepository cycles;
    private final LateCondonationBatchRepository batches;
    private final LateCondonationRecordRepository records;
    private final LeaveLedgerEntryRepository ledger;
    private final DailyAttendanceRepository attendance;
    private final EmployeeRepository employees;
    private final LateCondonationAuthorityResolver resolver;
    private final LatePenaltyReversalService reversals;
    private final PayrollComputationService payroll;
    private final LateCondonationAudit audit;

    public LateCondonationCycleService(LateCondonationCycleRepository cycles, LateCondonationBatchRepository batches, LateCondonationRecordRepository records,
            LeaveLedgerEntryRepository ledger, DailyAttendanceRepository attendance, EmployeeRepository employees, LateCondonationAuthorityResolver resolver,
            LatePenaltyReversalService reversals, PayrollComputationService payroll, LateCondonationAudit audit) {
        this.cycles = cycles; this.batches = batches; this.records = records; this.ledger = ledger; this.attendance = attendance; this.employees = employees;
        this.resolver = resolver; this.reversals = reversals; this.payroll = payroll; this.audit = audit;
    }

    protected LocalDate today() { return LocalDate.now(IST); }

    /** The authoritative payroll attendance period of a payroll month (26th previous month -> 25th), from the Payroll engine itself. */
    public PayrollComputationService.CycleDates period(int year, int month) {
        if (month < 1 || month > 12) throw new BusinessRuleViolationException("INVALID_PAYROLL_MONTH: month must be 1-12");
        return payroll.deriveCycleDates(year, month);
    }

    // ---- open / populate / prepare --------------------------------------------------------------------------

    /** Opens the (single) cycle of a payroll attendance period and populates it from the automatic penalties; returns the existing cycle if it is already open (idempotent). */
    @Transactional
    public LateCondonationCycle open(int year, int month, Long callerId) {
        var dates = period(year, month);
        if (dates.startDate().isAfter(today())) throw new BusinessRuleViolationException("PERIOD_NOT_STARTED: payroll attendance period " + dates.startDate() + " to " + dates.endDate() + " has not started");
        Optional<LateCondonationCycle> existing = cycles.findByPayrollYearAndPayrollMonth(year, month);
        if (existing.isPresent()) return existing.get();
        LateCondonationCycle cycle;
        try {
            cycle = cycles.saveAndFlush(new LateCondonationCycle(year, month, dates.startDate(), dates.endDate(), callerId));
        } catch (DataIntegrityViolationException e) {
            throw new BusinessRuleViolationException("CYCLE_ALREADY_EXISTS: a monthly cycle for this payroll attendance period was opened concurrently");
        }
        audit.record(cycle.getId(), null, null, "CYCLE_OPENED", callerId, null, Status.OPEN, "Payroll attendance period " + dates.startDate() + " to " + dates.endDate());
        int added = populate(cycle, callerId);
        audit.record(cycle.getId(), null, null, "CYCLE_POPULATED", callerId, null, Status.OPEN, added + " automatic penalty case(s) taken from the Attendance engine");
        return cycle;
    }

    /** Adds penalties generated after the cycle was opened (only while the Maker is still preparing). */
    @Transactional
    public int refresh(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.OPEN, Status.RETURNED_TO_MAKER);
        int added = populate(c, callerId);
        audit.record(c.getId(), null, null, "CYCLE_POPULATED", callerId, c.getStatus(), c.getStatus(), added + " newly generated penalty case(s) added");
        return added;
    }

    private int populate(LateCondonationCycle c, Long callerId) {
        List<LeaveLedgerEntry> penalties = ledger.findLatePenaltiesInPeriod(c.getPeriodStart(), c.getPeriodEnd());
        Map<Long, Integer> sequence = new HashMap<>();
        int added = 0;
        for (LeaveLedgerEntry d : penalties) {
            int instance = sequence.merge(d.getEmployee().getId(), 1, Integer::sum);
            if (d.getRelatedDailyAttendance() == null || records.existsByPenaltyLedgerEntryId(d.getId()) || ledger.existsByReversalOfId(d.getId())) continue;
            DailyAttendance day = attendance.findById(d.getRelatedDailyAttendance().getId()).orElse(null);
            if (day == null) continue;
            boolean lwp = "LWP".equalsIgnoreCase(d.getLeaveType().getCode());
            records.save(new LateCondonationRecord(c.getId(), d, day, instance, lwp));
            added++;
        }
        records.flush();
        return added;
    }

    @Transactional
    public LateCondonationRecord prepare(Long recordId, String remarks, boolean flagged, Long callerId) {
        LateCondonationRecord r = records.findById(recordId).orElseThrow(() -> new BusinessRuleViolationException("CASE_NOT_FOUND: no such case"));
        LateCondonationCycle c = lock(r.getCycleId());
        requireStatus(c, Status.OPEN, Status.RETURNED_TO_MAKER);
        String text = remarks == null ? null : remarks.trim();
        if (flagged && (text == null || text.length() < MIN_TEXT)) throw new BusinessRuleViolationException("REMARK_REQUIRED: a case flagged for clarification needs a remark");
        r = records.findById(recordId).orElseThrow();
        r.prepare(text == null || text.isEmpty() ? null : text, flagged, callerId);
        audit.record(c.getId(), null, r.getId(), "RECORD_PREPARED", callerId, null, flagged ? "FLAGGED" : "PREPARED", text);
        return records.saveAndFlush(r);
    }

    // ---- Maker -> HR Admin -----------------------------------------------------------------------------------

    @Transactional
    public LateCondonationCycle submit(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.OPEN, Status.RETURNED_TO_MAKER);
        if (records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(c.getId()).isEmpty()) throw new BusinessRuleViolationException("NOTHING_TO_SUBMIT: the cycle has no penalty cases");
        Status old = c.getStatus();
        c.setStatus(Status.SUBMITTED_TO_HR_ADMIN); c.submitted(callerId);
        audit.record(c.getId(), null, null, "SUBMITTED_BY_MAKER", callerId, old, c.getStatus(), null);
        return cycles.saveAndFlush(c);
    }

    @Transactional
    public LateCondonationCycle returnToMaker(Long cycleId, String reason, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.SUBMITTED_TO_HR_ADMIN);
        requireNotSubmitter(c, callerId);
        String why = requireText(reason, "REASON_REQUIRED: returning to the Maker needs a reason");
        c.setStatus(Status.RETURNED_TO_MAKER); c.setReturnReason(why);
        audit.record(c.getId(), null, null, "RETURNED_TO_MAKER", callerId, Status.SUBMITTED_TO_HR_ADMIN, c.getStatus(), why);
        return cycles.saveAndFlush(c);
    }

    @Transactional
    public LateCondonationCycle accept(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.SUBMITTED_TO_HR_ADMIN);
        requireNotSubmitter(c, callerId);
        c.setStatus(Status.READY_FOR_AUTHORITY); c.reviewed(callerId);
        audit.record(c.getId(), null, null, "ACCEPTED_BY_HR_ADMIN", callerId, Status.SUBMITTED_TO_HR_ADMIN, c.getStatus(), null);
        return cycles.saveAndFlush(c);
    }

    // ---- routing / forwarding --------------------------------------------------------------------------------

    /** Live (not frozen) routing of every case; a case whose authority cannot be determined is reported with a controlled error instead of being guessed. */
    @Transactional(readOnly = true)
    public List<RoutePreview> routingPreview(Long cycleId) {
        List<LateCondonationRecord> recs = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(cycleId);
        Map<Long, Employee> emps = employees.findAllById(recs.stream().map(LateCondonationRecord::getEmployeeId).collect(Collectors.toSet())).stream().collect(Collectors.toMap(Employee::getId, e -> e));
        Map<Long, RoutePreview> byEmployee = new HashMap<>();
        List<RoutePreview> out = new ArrayList<>();
        for (LateCondonationRecord r : recs) {
            RoutePreview p = byEmployee.computeIfAbsent(r.getEmployeeId(), id -> preview(emps.get(id)));
            out.add(new RoutePreview(r.getId(), p.employeeCode(), p.employeeName(), p.department(), p.posting(), p.authorityType(), p.authorityCode(), p.authorityName(), p.authorityRole(), p.rule(), p.scope(), p.errorCode(), p.error()));
        }
        return out;
    }

    private RoutePreview preview(Employee e) {
        String dept = e.getDepartment() == null ? null : e.getDepartment().getName();
        String posting = e.getDepartmentalPurchaseCentre() != null ? e.getDepartmentalPurchaseCentre().getName() : e.getRegionalOffice() == null ? null : e.getRegionalOffice().getName();
        try {
            var r = resolver.resolve(e, today());
            return new RoutePreview(null, e.getEmployeeCode(), e.getFullName(), dept, posting, r.type().name(), r.authority().getEmployeeCode(), r.authority().getFullName(), r.roleCode(), r.rule(), r.scope(), null, null);
        } catch (LateCondonationAuthorityResolver.RoutingException ex) {
            return new RoutePreview(null, e.getEmployeeCode(), e.getFullName(), dept, posting, null, null, null, null, null, null, ex.code(), ex.getMessage());
        }
    }

    /** Resolves every case, FREEZES the authority snapshot into authority-wise batches and hands them over. All-or-nothing: one unresolved case fails closed and forwards nothing. */
    @Transactional
    public LateCondonationCycle forward(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.READY_FOR_AUTHORITY);
        List<LateCondonationRecord> recs = records.findByCycleIdAndStatus(c.getId(), PREPARED);
        if (recs.isEmpty()) throw new BusinessRuleViolationException("NOTHING_TO_FORWARD: no prepared case");
        Map<Long, Employee> emps = employees.findAllById(recs.stream().map(LateCondonationRecord::getEmployeeId).collect(Collectors.toSet())).stream().collect(Collectors.toMap(Employee::getId, e -> e));
        LocalDate on = today();
        Map<Long, LateCondonationAuthorityResolver.Resolved> resolved = new HashMap<>();
        List<String> problems = new ArrayList<>();
        for (Long empId : new LinkedHashSet<>(recs.stream().map(LateCondonationRecord::getEmployeeId).toList())) {
            try { resolved.put(empId, resolver.resolve(emps.get(empId), on)); }
            catch (LateCondonationAuthorityResolver.RoutingException ex) { problems.add(emps.get(empId).getEmployeeCode() + " - " + ex.getMessage()); }
        }
        if (!problems.isEmpty()) {
            throw new LateCondonationAuthorityResolver.RoutingException("ROUTING_UNRESOLVED", problems.size() + " employee(s) have no resolvable competent authority; nothing was forwarded. "
                    + String.join("; ", problems.stream().limit(5).toList()));
        }
        Map<String, LateCondonationBatch> made = new LinkedHashMap<>();
        for (LateCondonationRecord r : recs) {
            var res = resolved.get(r.getEmployeeId());
            String key = res.type() + "/" + res.authority().getId();
            LateCondonationBatch b = made.get(key);
            if (b == null) {
                b = batches.saveAndFlush(new LateCondonationBatch(c.getId(), res.type(), res.authority(), res.roleCode(), res.rule(), res.scope(), callerId));
                made.put(key, b);
                audit.record(c.getId(), b.getId(), null, "AUTHORITY_RESOLVED", callerId, null, res.type(), res.authority().getEmployeeCode() + " (" + res.rule() + ")");
            }
            r.setBatchId(b.getId()); r.setStatus(PENDING_DECISION);
        }
        records.saveAll(recs); records.flush();
        c.setStatus(Status.FORWARDED_TO_AUTHORITIES); c.forwarded(callerId);
        audit.record(c.getId(), null, null, "FORWARDED_TO_AUTHORITIES", callerId, Status.READY_FOR_AUTHORITY, c.getStatus(), recs.size() + " case(s) in " + made.size() + " authority batch(es)");
        return cycles.saveAndFlush(c);
    }

    // ---- clarification loop ----------------------------------------------------------------------------------

    /** HR Personnel answers an authority's request for clarification; the case stays with the SAME frozen authority. */
    @Transactional
    public LateCondonationRecord clarify(Long recordId, String response, Long callerId) {
        LateCondonationRecord probe = records.findById(recordId).orElseThrow(() -> new BusinessRuleViolationException("CASE_NOT_FOUND: no such case"));
        LateCondonationCycle c = lock(probe.getCycleId());
        requireStatus(c, Status.FORWARDED_TO_AUTHORITIES, Status.PARTIALLY_DECIDED);
        LateCondonationRecord r = records.lockAll(List.of(recordId)).get(0);
        if (r.getStatus() != RETURNED_FOR_CLARIFICATION) throw new BusinessRuleViolationException("NOT_AWAITING_CLARIFICATION: the case is " + r.getStatus());
        r.clarify(requireText(response, "REMARK_REQUIRED: a clarification response is required"), callerId);
        audit.record(c.getId(), r.getBatchId(), r.getId(), "CLARIFICATION_PROVIDED", callerId, RETURNED_FOR_CLARIFICATION, CLARIFICATION_PROVIDED, r.getClarificationResponse());
        return records.saveAndFlush(r);
    }

    /** Sends every clarified case back to its own authority (no re-resolution, no new batch). */
    @Transactional
    public int resubmitClarified(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.FORWARDED_TO_AUTHORITIES, Status.PARTIALLY_DECIDED);
        List<LateCondonationRecord> recs = records.findByCycleIdAndStatus(c.getId(), CLARIFICATION_PROVIDED);
        for (LateCondonationRecord r : recs) {
            r.setStatus(PENDING_DECISION);
            audit.record(c.getId(), r.getBatchId(), r.getId(), "CLARIFICATION_RESUBMITTED", callerId, CLARIFICATION_PROVIDED, PENDING_DECISION, "returned to the same authority");
        }
        records.saveAll(recs);
        return recs.size();
    }

    // ---- compile / post / close ------------------------------------------------------------------------------

    @Transactional
    public LateCondonationCycle compile(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.DECISION_COMPLETE);
        if (c.getCompiledAt() != null) return c;
        c.compiled(callerId);
        audit.record(c.getId(), null, null, "DECISIONS_COMPILED", callerId, c.getStatus(), c.getStatus(), null);
        return cycles.saveAndFlush(c);
    }

    /**
     * Posts every APPROVED case through the accepted central reversal (linked, immutable +0.5, balance before/after). Idempotent and race-safe: the cycle row is
     * locked, a second call (double click / retry / second HR Admin) finds CONDONATION_POSTED and posts nothing, and each debit is additionally protected by the
     * central row lock + single-use reversal index. A case whose penalty was reversed meanwhile (e.g. by a regularization) is recorded, not double-posted.
     */
    @Transactional
    public PostResult post(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        if (c.getStatus() == Status.CONDONATION_POSTED || c.getStatus() == Status.CLOSED) {
            List<LateCondonationRecord> all = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(c.getId());
            return new PostResult(c.getId(), (int) all.stream().filter(r -> r.getStatus() == POSTED).count(), (int) all.stream().filter(r -> r.getStatus() == NOT_POSTED_ALREADY_REVERSED).count(),
                    (int) all.stream().filter(r -> r.getStatus() == PENALTY_RETAINED).count(), true);
        }
        requireStatus(c, Status.DECISION_COMPLETE);
        if (c.getCompiledAt() == null) throw new BusinessRuleViolationException("DECISIONS_NOT_COMPILED: compile the authority decisions before posting");
        Employee poster = employees.findById(callerId).orElseThrow(() -> new EmployeeNotFoundException(callerId));
        String period = c.getPeriodStart() + " to " + c.getPeriodEnd();
        int posted = 0, skipped = 0;
        for (LateCondonationRecord r : records.findByCycleIdAndStatus(c.getId(), APPROVED_FOR_CONDONATION)) {
            if (reversals.isReversed(r.getPenaltyLedgerEntryId())) { markSkipped(c, r, callerId); skipped++; continue; }
            Employee authority = employees.findById(r.getDecidedBy()).orElseThrow(() -> new EmployeeNotFoundException(r.getDecidedBy()));
            try {
                LeaveLedgerEntry reversal = reversals.reverse(r.getPenaltyLedgerEntryId(), LatePenaltyReversalService.Origin.MONTHLY_CONDONATION, poster, authority, r.getId(),
                        "Monthly late-attendance condonation, payroll period " + period + ", approved by " + authority.getFullName() + (r.getDecisionRemark() == null ? "" : ": " + r.getDecisionRemark()));
                r.posted(callerId, reversal.getId());
                audit.record(c.getId(), r.getBatchId(), r.getId(), "REVERSAL_POSTED", callerId, APPROVED_FOR_CONDONATION, POSTED, "reversal ledger #" + reversal.getId() + " of penalty ledger #" + r.getPenaltyLedgerEntryId());
                posted++;
            } catch (BusinessRuleViolationException e) {
                if (e.getMessage() != null && e.getMessage().startsWith("PENALTY_ALREADY_REVERSED")) { markSkipped(c, r, callerId); skipped++; } else throw e;
            }
        }
        records.flush();
        c.setStatus(Status.CONDONATION_POSTED); c.posted(callerId);
        int retained = records.findByCycleIdAndStatus(c.getId(), PENALTY_RETAINED).size();
        audit.record(c.getId(), null, null, "CONDONATIONS_POSTED", callerId, Status.DECISION_COMPLETE, c.getStatus(), posted + " posted, " + skipped + " already reversed, " + retained + " retained");
        cycles.saveAndFlush(c);
        return new PostResult(c.getId(), posted, skipped, retained, false);
    }

    private void markSkipped(LateCondonationCycle c, LateCondonationRecord r, Long callerId) {
        r.setStatus(NOT_POSTED_ALREADY_REVERSED);
        audit.record(c.getId(), r.getBatchId(), r.getId(), "REVERSAL_SKIPPED_ALREADY_REVERSED", callerId, APPROVED_FOR_CONDONATION, NOT_POSTED_ALREADY_REVERSED, "the penalty had already been reversed by another route");
    }

    @Transactional
    public LateCondonationCycle close(Long cycleId, Long callerId) {
        LateCondonationCycle c = lock(cycleId);
        requireStatus(c, Status.CONDONATION_POSTED);
        long open = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(c.getId()).stream()
                .filter(r -> r.getStatus() != POSTED && r.getStatus() != PENALTY_RETAINED && r.getStatus() != NOT_POSTED_ALREADY_REVERSED).count();
        if (open > 0) throw new BusinessRuleViolationException("UNRESOLVED_CASES: " + open + " case(s) are not resolved; the cycle cannot be closed");
        c.setStatus(Status.CLOSED); c.closed(callerId);
        audit.record(c.getId(), null, null, "CYCLE_CLOSED", callerId, Status.CONDONATION_POSTED, c.getStatus(), null);
        return cycles.saveAndFlush(c);
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    LateCondonationCycle lock(Long id) {
        return cycles.findForUpdate(id).orElseThrow(() -> new BusinessRuleViolationException("CYCLE_NOT_FOUND: no such monthly cycle"));
    }

    static void requireStatus(LateCondonationCycle c, Status... allowed) {
        if (!Set.of(allowed).contains(c.getStatus())) throw new BusinessRuleViolationException("INVALID_CYCLE_STATE: the cycle is " + c.getStatus() + ", expected " + Arrays.toString(allowed));
    }

    private static void requireNotSubmitter(LateCondonationCycle c, Long callerId) {
        if (callerId != null && callerId.equals(c.getSubmittedBy())) throw new AccessDeniedException("SELF_REVIEW_FORBIDDEN: the Maker who submitted the set cannot review it");
    }

    static String requireText(String s, String message) {
        String t = s == null ? "" : s.trim();
        if (t.length() < MIN_TEXT) throw new BusinessRuleViolationException(message);
        if (t.length() > 500) throw new BusinessRuleViolationException("TEXT_TOO_LONG: at most 500 characters");
        return t;
    }

    static boolean isUnresolved(LateCondonationRecord.Status s) { return UNRESOLVED.contains(s); }
}
