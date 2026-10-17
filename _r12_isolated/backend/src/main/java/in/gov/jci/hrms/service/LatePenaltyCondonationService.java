package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Late-attendance CL penalty condonation (employee / authorised actor requests, a competent authority decides inside the configured working-day window)
 * and administrative correction (an explicitly permitted HR actor posts the reversal directly, with a mandatory reason). Neither ever edits the automatic
 * debit: an approval / correction is exactly one linked, immutable +0.5 ledger reversal posted by {@link LatePenaltyReversalService}; a rejection leaves
 * the debit standing. Authority is decided by the caller-supplied, RBAC-resolved flags (the controller resolves them from the DB-backed permission
 * assignments) - there is no role-name shortcut anywhere in here, and SYSTEM_ADMIN holds none of the permissions.
 */
@Service
public class LatePenaltyCondonationService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final int MIN_REASON = 5;
    private static final int MAX_ROWS = 300;

    /** RBAC decisions made by the controller for the calling user, per target employee. */
    public interface Authority {
        boolean canView(Long employeeId);
        boolean canRequestFor(Long employeeId);
        boolean canDecide(Long employeeId);
        boolean canReverse(Long employeeId);
    }

    public record PenaltyRow(Long penaltyLedgerEntryId, Long dailyAttendanceId, Long employeeId, String employeeCode, String employeeName, LocalDate attendanceDate,
            String leaveTypeCode, BigDecimal penaltyDays, String penaltyDescription, boolean requiresPayrollCorrection,
            Long requestId, String requestType, String status, String reason, Long requestedById, String requestedByName, Instant requestedAt,
            LocalDate windowDeadline, boolean windowOpen, String decidedByName, Instant decidedAt, String decisionRemarks,
            Long reversalLedgerEntryId, BigDecimal reversalDays, BigDecimal balanceBefore, BigDecimal balanceAfter,
            boolean canRequest, boolean canDecide, boolean canReverse,
            String monthlyStatus, String monthlyAuthority, String monthlyDecisionRemark, String monthlyPeriod) { }

    private final LeaveLedgerEntryRepository ledger;
    private final DailyAttendanceRepository attendance;
    private final EmployeeRepository employees;
    private final LatePenaltyReversalRequestRepository requests;
    private final LatePenaltyReversalEventRepository events;
    private final LatePenaltyReversalService reversals;
    private final AttendanceWorkingDayCalendar calendar;
    private final SupervisorResolutionService supervisors;
    private final LateCondonationRecordRepository monthlyRecords;
    private final LateCondonationBatchRepository monthlyBatches;
    private final LateCondonationCycleRepository monthlyCycles;

    public LatePenaltyCondonationService(LeaveLedgerEntryRepository ledger, DailyAttendanceRepository attendance, EmployeeRepository employees,
            LatePenaltyReversalRequestRepository requests, LatePenaltyReversalEventRepository events, LatePenaltyReversalService reversals,
            AttendanceWorkingDayCalendar calendar, SupervisorResolutionService supervisors,
            LateCondonationRecordRepository monthlyRecords, LateCondonationBatchRepository monthlyBatches, LateCondonationCycleRepository monthlyCycles) {
        this.monthlyRecords = monthlyRecords; this.monthlyBatches = monthlyBatches; this.monthlyCycles = monthlyCycles;
        this.ledger = ledger; this.attendance = attendance; this.employees = employees; this.requests = requests; this.events = events;
        this.reversals = reversals; this.calendar = calendar; this.supervisors = supervisors;
    }

    protected LocalDate today() { return LocalDate.now(IST); }

    // ---- normal condonation ---------------------------------------------------------------------------------

    /** Raises a condonation request for the employee's own penalty (self) or, with the RBAC REQUEST permission, on behalf of another employee. */
    @Transactional
    public LatePenaltyReversalRequest requestCondonation(Long employeeId, LocalDate attendanceDate, String reason, Long callerEmployeeId, boolean onBehalfPermitted) {
        if (!employeeId.equals(callerEmployeeId) && !onBehalfPermitted) {
            throw new AccessDeniedException("Not authorised to request condonation of another employee's late-attendance penalty");
        }
        String why = requireReason(reason);
        Employee caller = employee(callerEmployeeId);
        DailyAttendance day = attendance.findByEmployeeIdAndAttendanceDate(employeeId, attendanceDate)
                .orElseThrow(() -> new BusinessRuleViolationException("NO_ATTENDANCE_RECORD: no attendance record for employee " + employeeId + " on " + attendanceDate));
        LeaveLedgerEntry debit = reversals.originalDebitFor(day.getId());
        if (debit == null) {
            throw new BusinessRuleViolationException("NO_LATE_PENALTY: no automatic late-attendance leave penalty was debited for " + attendanceDate);
        }
        if ("LWP".equalsIgnoreCase(debit.getLeaveType().getCode())) {
            throw new BusinessRuleViolationException("LWP_PENALTY_REQUIRES_PAYROLL_CORRECTION: this penalty fell to Leave Without Pay; it cannot be condoned through the leave ledger");
        }
        assertNoLiveOrReversed(debit);
        assertNotUnderMonthlyGovernance(debit, attendanceDate);

        int windowDays = calendar.windowWorkingDays(attendanceDate);
        LocalDate deadline = calendar.deadline(day.getEmployee(), attendanceDate, windowDays);
        if (today().isAfter(deadline)) {
            throw new BusinessRuleViolationException("CONDONATION_WINDOW_EXPIRED: a request had to be raised within " + windowDays + " working days of " + attendanceDate
                    + " (by " + deadline + "); use an administrative correction");
        }
        LatePenaltyReversalRequest r = new LatePenaltyReversalRequest(LatePenaltyReversalRequest.Type.CONDONATION, day, debit, why, caller);
        r.setWindow(windowDays, deadline);
        supervisors.resolveSupervisor(employeeId).ifPresent(s -> r.setDesignatedApprover(s.employee()));
        LatePenaltyReversalRequest saved = save(r);
        events.save(new LatePenaltyReversalEvent(saved.getId(), "CONDONATION_REQUESTED", callerEmployeeId, why));
        return saved;
    }

    /**
     * Approves / rejects a pending condonation. The request row is locked first, then the original debit and the balance inside the reversal service, so two
     * approvers (or a double click / retry) serialise and exactly one reversal is ever posted; the loser sees ALREADY_DECIDED.
     * {@code holdsApprovePermission}: the caller holds ATTENDANCE_LATE_CONDONATION_APPROVE in a scope covering the employee (resolved by RBAC).
     */
    @Transactional
    public LatePenaltyReversalRequest decide(Long requestId, boolean approve, String remarks, Long callerEmployeeId, boolean holdsApprovePermission) {
        LatePenaltyReversalRequest r = requests.findForUpdate(requestId)
                .orElseThrow(() -> new BusinessRuleViolationException("REQUEST_NOT_FOUND: condonation request " + requestId + " does not exist"));
        if (r.getRequestType() != LatePenaltyReversalRequest.Type.CONDONATION) {
            throw new BusinessRuleViolationException("NOT_A_CONDONATION_REQUEST: request " + requestId + " is an administrative correction");
        }
        if (monthlyRecords.existsByPenaltyLedgerEntryId(r.getOriginalLedgerEntry().getId())) {
            throw new BusinessRuleViolationException("HANDLED_BY_MONTHLY_CYCLE: this penalty is a case of the monthly condonation cycle and is decided by the competent authority there");
        }
        Long employeeId = r.getEmployee().getId();
        if (callerEmployeeId.equals(employeeId) || callerEmployeeId.equals(r.getRequestedBy().getId())) {
            throw new AccessDeniedException("SELF_APPROVAL_FORBIDDEN: the employee or the person who raised the request cannot decide it");
        }
        boolean designated = r.getDesignatedApprover() != null && r.getDesignatedApprover().getId().equals(callerEmployeeId);
        if (!designated && !holdsApprovePermission) {
            throw new AccessDeniedException("Not the competent authority for late-attendance condonation request " + requestId);
        }
        if (r.getStatus() != LatePenaltyReversalRequest.Status.PENDING) {
            throw new BusinessRuleViolationException("ALREADY_DECIDED: condonation request " + requestId + " is already " + r.getStatus());
        }
        Employee decider = employee(callerEmployeeId);
        String note = remarks == null ? null : remarks.trim();
        if (approve) {
            LeaveLedgerEntry reversal = reversals.reverse(r.getOriginalLedgerEntry().getId(), LatePenaltyReversalService.Origin.CONDONATION, decider, decider, r.getId(), r.getReason());
            r.approve(decider, note, reversal);
            events.save(new LatePenaltyReversalEvent(r.getId(), "CONDONATION_APPROVED", callerEmployeeId, "reversal ledger #" + reversal.getId() + (note == null ? "" : ": " + note)));
        } else {
            if (note == null || note.length() < MIN_REASON) {
                throw new BusinessRuleViolationException("REASON_REQUIRED: a rejection needs a reason");
            }
            r.reject(decider, note);
            events.save(new LatePenaltyReversalEvent(r.getId(), "CONDONATION_REJECTED", callerEmployeeId, note));
        }
        return requests.saveAndFlush(r);
    }

    // ---- administrative correction --------------------------------------------------------------------------

    /**
     * Administrative correction of a penalty: same immutable linked reversal, posted directly by an actor holding ATTENDANCE_CL_PENALTY_REVERSE (checked
     * in scope by the controller). It is refused when the penalty is already reversed (including by an approved condonation) or a condonation is still
     * pending, and never for one's own penalty.
     */
    @Transactional
    public LatePenaltyReversalRequest administrativeCorrection(Long penaltyLedgerEntryId, String reason, Long callerEmployeeId) {
        String why = requireReason(reason);
        // Locking the debit first fixes the lock order (debit, then balance) shared with the condonation approval.
        LeaveLedgerEntry debit = ledger.lockRow(penaltyLedgerEntryId).flatMap(ledger::findById)
                .orElseThrow(() -> new BusinessRuleViolationException("PENALTY_NOT_FOUND: no such ledger entry " + penaltyLedgerEntryId));
        if (debit.getSource() != LeaveLedgerSource.AUTO_LATE_DEDUCTION) {
            throw new BusinessRuleViolationException("NOT_A_LATE_ATTENDANCE_PENALTY: ledger entry " + penaltyLedgerEntryId + " is not an automatic late-attendance debit");
        }
        if (debit.getEmployee().getId().equals(callerEmployeeId)) {
            throw new AccessDeniedException("SELF_APPROVAL_FORBIDDEN: an administrative correction of one's own penalty must be made by someone else");
        }
        assertNoLiveOrReversed(debit);
        Employee actor = employee(callerEmployeeId);
        DailyAttendance day = debit.getRelatedDailyAttendance() == null ? null : attendance.findById(debit.getRelatedDailyAttendance().getId()).orElse(null);
        if (day == null) throw new BusinessRuleViolationException("PENALTY_ATTENDANCE_MISSING: the attendance event of the penalty is missing");
        // A penalty of a payroll period that the monthly governance (Maker -> HR Admin -> Authority -> HR posting) covers can only be reversed there: no side door.
        assertNotUnderMonthlyGovernance(debit, day.getAttendanceDate());
        LeaveLedgerEntry reversal = reversals.reverse(debit.getId(), LatePenaltyReversalService.Origin.ADMIN_CORRECTION, actor, actor, null, why);
        LatePenaltyReversalRequest r = new LatePenaltyReversalRequest(LatePenaltyReversalRequest.Type.ADMIN_CORRECTION, day, debit, why, actor);
        r.approve(actor, why, reversal);
        r = save(r);
        events.save(new LatePenaltyReversalEvent(r.getId(), "ADMIN_CORRECTION_POSTED", callerEmployeeId,
                "penalty ledger #" + debit.getId() + " (attendance " + day.getAttendanceDate() + ") -> reversal ledger #" + reversal.getId() + ": " + why));
        return r;
    }

    // ---- reads ---------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Long employeeIdOfRequest(Long requestId) {
        return requests.employeeIdOf(requestId)
                .orElseThrow(() -> new BusinessRuleViolationException("REQUEST_NOT_FOUND: condonation request " + requestId + " does not exist"));
    }

    @Transactional(readOnly = true)
    public Long employeeIdOfPenalty(Long penaltyLedgerEntryId) {
        return ledger.employeeIdOf(penaltyLedgerEntryId)
                .orElseThrow(() -> new BusinessRuleViolationException("PENALTY_NOT_FOUND: no such ledger entry " + penaltyLedgerEntryId));
    }

    /** Administrative queue: every automatic late penalty in the period with its condonation / reversal state, limited to employees the caller may view. */
    @Transactional(readOnly = true)
    public List<PenaltyRow> queue(Long employeeId, LocalDate from, LocalDate to, String status, String type, Long callerEmployeeId, Authority authority) {
        LocalDate end = to != null ? to : today();
        LocalDate start = from != null ? from : end.minusDays(90);
        var page = PageRequest.of(0, 1000);
        List<LeaveLedgerEntry> debits = employeeId != null ? ledger.findLatePenaltiesOf(employeeId, start, end, page) : ledger.findLatePenalties(start, end, page);
        return rows(debits, callerEmployeeId, authority).stream()
                .filter(r -> authority.canView(r.employeeId()))
                .filter(r -> status == null || status.isBlank() || r.status().equalsIgnoreCase(status))
                .filter(r -> type == null || type.isBlank() || (r.requestType() != null && r.requestType().equalsIgnoreCase(type)))
                .limit(MAX_ROWS).toList();
    }

    /** ESS: the employee's own penalties and what became of them. */
    @Transactional(readOnly = true)
    public List<PenaltyRow> mine(Long callerEmployeeId, LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : today();
        LocalDate start = from != null ? from : end.minusDays(180);
        Authority self = new Authority() {
            public boolean canView(Long e) { return callerEmployeeId.equals(e); }
            public boolean canRequestFor(Long e) { return callerEmployeeId.equals(e); }
            public boolean canDecide(Long e) { return false; }
            public boolean canReverse(Long e) { return false; }
        };
        return rows(ledger.findLatePenaltiesOf(callerEmployeeId, start, end, PageRequest.of(0, 500)), callerEmployeeId, self);
    }

    /** Requests routed to the caller as the designated approver (reporting / forwarding authority) and still pending - no RBAC permission needed to see or decide these. */
    @Transactional(readOnly = true)
    public List<PenaltyRow> awaitingDecisionOf(Long callerEmployeeId) {
        List<LeaveLedgerEntry> debits = requests.findByDesignatedApproverIdAndStatus(callerEmployeeId, LatePenaltyReversalRequest.Status.PENDING).stream()
                .map(LatePenaltyReversalRequest::getOriginalLedgerEntry).toList();
        Authority none = new Authority() {
            public boolean canView(Long e) { return true; }
            public boolean canRequestFor(Long e) { return false; }
            public boolean canDecide(Long e) { return false; }
            public boolean canReverse(Long e) { return false; }
        };
        return rows(debits, callerEmployeeId, none);
    }

    @Transactional(readOnly = true)
    public List<LatePenaltyReversalEvent> eventsOf(Long requestId) { return events.findByRequestIdOrderByIdAsc(requestId); }

    // ---- internals -----------------------------------------------------------------------------------------

    private List<PenaltyRow> rows(List<LeaveLedgerEntry> debits, Long callerId, Authority authority) {
        if (debits.isEmpty()) return List.of();
        List<Long> ids = debits.stream().map(LeaveLedgerEntry::getId).toList();
        Map<Long, List<LatePenaltyReversalRequest>> byDebit = requests.findByOriginalLedgerEntryIdIn(ids).stream()
                .collect(Collectors.groupingBy(r -> r.getOriginalLedgerEntry().getId()));
        Map<Long, LeaveLedgerEntry> reversalOf = ledger.findByReversalOfIdIn(ids).stream().collect(Collectors.toMap(e -> e.getReversalOf().getId(), e -> e));
        LocalDate today = today();
        Map<Long, LateCondonationRecord> monthly = monthlyRecords.findByPenaltyLedgerEntryIdIn(ids).stream().collect(Collectors.toMap(LateCondonationRecord::getPenaltyLedgerEntryId, m -> m));
        Map<Long, LateCondonationBatch> monthlyBatchById = monthlyBatches.findAllById(monthly.values().stream().map(LateCondonationRecord::getBatchId).filter(Objects::nonNull).collect(Collectors.toSet())).stream().collect(Collectors.toMap(LateCondonationBatch::getId, b -> b));
        Map<Long, LateCondonationCycle> monthlyCycleById = monthlyCycles.findAllById(monthly.values().stream().map(LateCondonationRecord::getCycleId).collect(Collectors.toSet())).stream().collect(Collectors.toMap(LateCondonationCycle::getId, c -> c));
        List<PenaltyRow> out = new ArrayList<>();
        for (LeaveLedgerEntry d : debits) {
            List<LatePenaltyReversalRequest> rs = byDebit.getOrDefault(d.getId(), List.of());
            LatePenaltyReversalRequest live = rs.stream().filter(x -> x.getStatus() != LatePenaltyReversalRequest.Status.REJECTED).findFirst().orElse(null);
            LatePenaltyReversalRequest shown = live != null ? live : rs.stream().max(Comparator.comparing(LatePenaltyReversalRequest::getId)).orElse(null);
            LeaveLedgerEntry reversal = reversalOf.get(d.getId());
            LateCondonationRecord monthlyRec = monthly.get(d.getId());
            boolean lwp = "LWP".equalsIgnoreCase(d.getLeaveType().getCode());
            Employee emp = d.getEmployee();
            LocalDate attDate = d.getRelatedDailyAttendance() != null ? d.getRelatedDailyAttendance().getAttendanceDate() : d.getEntryDate();
            LocalDate deadline = shown != null && shown.getWindowDeadline() != null ? shown.getWindowDeadline() : null;
            boolean windowOpen;
            if (deadline != null) { windowOpen = !today.isAfter(deadline); }
            else {
                try { windowOpen = !today.isAfter(calendar.deadline(emp, attDate, calendar.windowWorkingDays(attDate))); }
                catch (RuntimeException e) { windowOpen = false; }
                try { deadline = calendar.deadline(emp, attDate, calendar.windowWorkingDays(attDate)); } catch (RuntimeException ignored) { /* calendar not configured - window shown closed */ }
            }
            boolean open = live == null && reversal == null && !lwp;
            String status = reversal != null ? "APPROVED"
                    : live != null ? live.getStatus().name() : shown != null ? shown.getStatus().name() : "NO_REQUEST";
            boolean pending = live != null && live.getStatus() == LatePenaltyReversalRequest.Status.PENDING;
            boolean decide = pending && !callerId.equals(emp.getId()) && !callerId.equals(live.getRequestedBy().getId())
                    && (authority.canDecide(emp.getId()) || (live.getDesignatedApprover() != null && live.getDesignatedApprover().getId().equals(callerId)));
            out.add(new PenaltyRow(d.getId(), d.getRelatedDailyAttendance() == null ? null : d.getRelatedDailyAttendance().getId(), emp.getId(), emp.getEmployeeCode(), emp.getFullName(), attDate,
                    d.getLeaveType().getCode(), d.getDeltaDays().abs(), d.getDescription(), lwp,
                    shown == null ? null : shown.getId(), shown == null ? null : shown.getRequestType().name(), status, shown == null ? null : shown.getReason(),
                    shown == null ? null : shown.getRequestedBy().getId(), shown == null ? null : shown.getRequestedBy().getFullName(), shown == null ? null : shown.getRequestedAt(),
                    deadline, windowOpen, shown == null || shown.getDecidedBy() == null ? null : shown.getDecidedBy().getFullName(), shown == null ? null : shown.getDecidedAt(),
                    shown == null ? null : shown.getDecisionRemarks(),
                    reversal == null ? null : reversal.getId(), reversal == null ? null : reversal.getDeltaDays(), reversal == null ? null : reversal.getPreBalance(), reversal == null ? null : reversal.getPostBalance(),
                    open && windowOpen && monthlyRec == null && !monthlyCycles.existsByPeriodStartLessThanEqualAndPeriodEndGreaterThanEqual(attDate, attDate) && (callerId.equals(emp.getId()) || authority.canRequestFor(emp.getId())), decide,
                    open && !callerId.equals(emp.getId()) && authority.canReverse(emp.getId()),
                    monthlyRec == null ? null : monthlyLabel(monthlyRec), monthlyRec == null || monthlyRec.getBatchId() == null ? null : monthlyBatchById.get(monthlyRec.getBatchId()).getAuthorityName(),
                    monthlyRec == null ? null : monthlyRec.getDecisionRemark(), monthlyRec == null ? null : LateCondonationReportService.periodLabel(monthlyCycleById.get(monthlyRec.getCycleId()).getPeriodStart(), monthlyCycleById.get(monthlyRec.getCycleId()).getPeriodEnd())));
        }
        return out;
    }

    /** The employee-request path and the administrative correction may never compete with, or bypass, the monthly governance workflow (a case in a cycle, or any cycle already opened for the period, blocks them). */
    private void assertNotUnderMonthlyGovernance(LeaveLedgerEntry debit, LocalDate attendanceDate) {
        if (monthlyRecords.existsByPenaltyLedgerEntryId(debit.getId()) || monthlyCycles.existsByPeriodStartLessThanEqualAndPeriodEndGreaterThanEqual(attendanceDate, attendanceDate)) {
            throw new BusinessRuleViolationException("HANDLED_BY_MONTHLY_CYCLE: condonation for this payroll attendance period is handled through the monthly HR Personnel workflow (Maker -> HR Admin -> competent authority -> HR posting); no employee request or administrative correction is possible");
        }
    }

    private static String monthlyLabel(LateCondonationRecord m) {
        return switch (m.getStatus()) {
            case PREPARED -> "UNDER_MONTHLY_HR_PREPARATION";
            case PENDING_DECISION, CLARIFICATION_PROVIDED -> "FORWARDED_FOR_AUTHORITY_DECISION";
            case RETURNED_FOR_CLARIFICATION -> "RETURNED_FOR_CLARIFICATION";
            case APPROVED_FOR_CONDONATION -> "APPROVED_FOR_CONDONATION";
            case PENALTY_RETAINED -> "PENALTY_RETAINED";
            case POSTED -> "CONDONATION_POSTED";
            case NOT_POSTED_ALREADY_REVERSED -> "ALREADY_REVERSED";
        };
    }

    private void assertNoLiveOrReversed(LeaveLedgerEntry debit) {
        if (reversals.isReversed(debit.getId())) {
            throw new BusinessRuleViolationException("PENALTY_ALREADY_REVERSED: this penalty has already been reversed; it cannot be condoned or corrected again");
        }
        boolean pending = requests.findByOriginalLedgerEntryIdIn(List.of(debit.getId())).stream().anyMatch(x -> x.getStatus() == LatePenaltyReversalRequest.Status.PENDING);
        if (pending) {
            throw new BusinessRuleViolationException("CONDONATION_ALREADY_PENDING: a condonation request for this penalty is already awaiting a decision");
        }
    }

    private LatePenaltyReversalRequest save(LatePenaltyReversalRequest r) {
        try {
            return requests.saveAndFlush(r);
        } catch (DataIntegrityViolationException e) {
            throw new BusinessRuleViolationException("CONDONATION_ALREADY_PENDING: another request or reversal for this penalty was recorded concurrently");
        }
    }

    private String requireReason(String reason) {
        String t = reason == null ? "" : reason.trim();
        if (t.length() < MIN_REASON) throw new BusinessRuleViolationException("REASON_REQUIRED: a reason of at least " + MIN_REASON + " characters is mandatory");
        if (t.length() > 500) throw new BusinessRuleViolationException("REASON_TOO_LONG: at most 500 characters");
        return t;
    }

    private Employee employee(Long id) { return employees.findById(id).orElseThrow(() -> new EmployeeNotFoundException(id)); }
}
