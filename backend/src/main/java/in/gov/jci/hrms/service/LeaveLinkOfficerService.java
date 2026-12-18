package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.entity.LeaveLinkOfficerAssignment.Intimation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Link Officer: a temporary WORK-CONTINUITY officer for an employee on leave of MORE THAN 3 DAYS.
 *
 * <p>Deliberately independent of the sanction/forwarding machinery: no dependency on LeaveSanctionAuthorityResolver, the frozen route, PIMS reporting
 * hierarchy, post incumbency (read only to DISPLAY a candidate's post) or functional-authority assignments. A Link Officer is not a route node, does not
 * substitute for a sanctioning authority and gains no post, reporting authority or permission. The system only PROPOSES candidates - the Reporting/
 * Forwarding Officer (the current assignee of the application) selects; nothing is ever auto-selected. Acknowledgement is recorded but is NOT a
 * prerequisite for sanction. Assignments are effective only for the leave period and are never rewritten: replacement, curtailment, extension and
 * cancellation create/close rows and append audit events.
 */
@Service
@Transactional(readOnly = true)
public class LeaveLinkOfficerService {
    /** Leave strictly longer than this many days needs a valid Link Officer at the forwarding and sanction stages. */
    public static final BigDecimal THRESHOLD_DAYS = new BigDecimal("3");
    private static final List<LeaveApplicationStatus> OPEN = List.of(LeaveApplicationStatus.PENDING_APPROVAL, LeaveApplicationStatus.APPROVED);

    public record Conflict(Long applicationId, String status, String leaveType, LocalDate from, LocalDate to) {}
    public record OverlappingAssignment(Long assignmentId, Long leaveApplicationId, LocalDate from, LocalDate to) {}
    public record Candidate(Long employeeId, String employeeCode, String name, String designation, String post, String departmentName, String officeName,
                            boolean eligible, String availability, List<String> blockers, List<String> warnings,
                            List<Conflict> leaveConflicts, List<OverlappingAssignment> overlappingLinkOfficerAssignments) {}

    private final LeaveLinkOfficerAssignmentRepository assignments;
    private final LeaveLinkOfficerEventRepository events;
    private final LeaveApplicationRepository leaves;
    private final EmployeeRepository employees;
    private final PostIncumbencyRepository incumbencies;
    private final EmailService email;

    public LeaveLinkOfficerService(LeaveLinkOfficerAssignmentRepository assignments, LeaveLinkOfficerEventRepository events, LeaveApplicationRepository leaves,
                                   EmployeeRepository employees, PostIncumbencyRepository incumbencies, EmailService email) {
        this.assignments = assignments; this.events = events; this.leaves = leaves; this.employees = employees; this.incumbencies = incumbencies; this.email = email;
    }

    public static boolean isRequiredFor(LeaveApplication a) { return a.getTotalDays() != null && CombinedLeaveGroup.days(a).compareTo(THRESHOLD_DAYS) > 0; }

    // ---- candidates (read-only, never selects) ---------------------------------------------------------------

    public List<Candidate> candidates(Long applicationId, Long actorEmployeeId) {
        LeaveApplication a = leaves.findById(applicationId).orElseThrow(() -> rule("LEAVE_APPLICATION_NOT_FOUND"));
        requireAssignee(a, actorEmployeeId);
        requireOpenForSelection(a);
        Employee applicant = a.getEmployee();
        List<Employee> pool = employees.findLinkOfficerPool(applicant.getId(), applicant.getDepartment() == null ? null : applicant.getDepartment().getId(),
                applicant.getRegionalOffice() == null ? null : applicant.getRegionalOffice().getId(), inServiceStatuses());
        pool = pool.stream().filter(e -> !e.getId().equals(actorEmployeeId)).toList();   // the selecting officer cannot be their own delegate
        if (pool.isEmpty()) return List.of();
        List<Long> ids = pool.stream().map(Employee::getId).toList();
        Map<Long, List<LeaveApplication>> leaveByEmp = leaves.findConflictingForEmployees(ids, CombinedLeaveGroup.start(a), CombinedLeaveGroup.end(a), OPEN).stream()
                .collect(Collectors.groupingBy(l -> l.getEmployee().getId()));
        Map<Long, List<LeaveLinkOfficerAssignment>> loByEmp = assignments.findLiveOverlapping(ids, CombinedLeaveGroup.start(a), CombinedLeaveGroup.end(a), a.getId()).stream()
                .collect(Collectors.groupingBy(x -> x.getLinkOfficer().getId()));
        Map<Long, String> postByEmp = incumbencies.findActiveByEmployeeIds(ids).stream()
                .collect(Collectors.toMap(i -> i.getEmployee().getId(), i -> i.getPost().getTitle(), (x, y) -> x));
        return pool.stream().map(e -> assess(e, leaveByEmp.getOrDefault(e.getId(), List.of()), loByEmp.getOrDefault(e.getId(), List.of()), postByEmp.get(e.getId())))
                .sorted(Comparator.comparing(Candidate::name, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))).toList();
    }

    private Candidate assess(Employee e, List<LeaveApplication> leave, List<LeaveLinkOfficerAssignment> lo, String post) {
        List<String> blockers = new ArrayList<>(), warnings = new ArrayList<>();
        List<Conflict> conflicts = leave.stream().map(l -> new Conflict(l.getId(), l.getStatus().name(), l.getLeaveType().getCode(), l.getStartDate(), l.getEndDate())).toList();
        if (leave.stream().anyMatch(l -> l.getStatus() == LeaveApplicationStatus.APPROVED)) blockers.add("SANCTIONED_LEAVE_OVERLAP");
        if (leave.stream().anyMatch(l -> l.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL)) warnings.add("PENDING_LEAVE_OVERLAP");
        List<OverlappingAssignment> overlaps = lo.stream().map(x -> new OverlappingAssignment(x.getId(), x.getLeaveApplication().getId(), x.getEffectiveFrom(), x.getEffectiveTo())).toList();
        if (!lo.isEmpty()) warnings.add("OVERLAPPING_LINK_OFFICER_ASSIGNMENT");
        String availability = !blockers.isEmpty() ? "UNAVAILABLE" : !warnings.isEmpty() ? "CAUTION" : "AVAILABLE";
        return new Candidate(e.getId(), e.getEmployeeCode(), e.getFullName(), e.getDesignation() == null ? null : e.getDesignation().getTitle(), post,
                e.getDepartment() == null ? null : e.getDepartment().getName(), e.getRegionalOffice() == null ? null : e.getRegionalOffice().getName(),
                blockers.isEmpty(), availability, blockers, warnings, conflicts, overlaps);
    }

    // ---- selection (explicit, by the current assignee) -------------------------------------------------------

    @Transactional
    public LeaveLinkOfficerAssignment select(Long applicationId, Long linkOfficerEmployeeId, String remarks, boolean acceptWarnings, Long actorEmployeeId) {
        if (actorEmployeeId == null) throw rule("ACTOR_EMPLOYEE_REQUIRED");
        if (linkOfficerEmployeeId == null) throw rule("LINK_OFFICER_REQUIRED");
        LeaveApplication a = leaves.findForUpdate(applicationId).orElseThrow(() -> rule("LEAVE_APPLICATION_NOT_FOUND"));
        requireAssignee(a, actorEmployeeId);
        requireOpenForSelection(a);
        Candidate c = candidates(applicationId, actorEmployeeId).stream().filter(x -> x.employeeId().equals(linkOfficerEmployeeId)).findFirst()
                .orElseThrow(() -> rule("LINK_OFFICER_NOT_ELIGIBLE"));   // not applicant, not in the department/place-of-posting pool, or not in service
        if (!c.eligible()) throw rule("LINK_OFFICER_UNAVAILABLE: " + String.join(",", c.blockers()));
        if (!c.warnings().isEmpty() && !acceptWarnings) throw rule("LINK_OFFICER_WARNINGS_NOT_ACCEPTED: " + String.join(",", c.warnings()));
        Employee officer = employees.findById(linkOfficerEmployeeId).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));
        Employee actor = employees.findById(actorEmployeeId).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));

        Optional<LeaveLinkOfficerAssignment> live = assignments.findLiveByLeave(applicationId);
        if (live.isPresent() && live.get().getStatus() == LeaveLinkOfficerAssignment.Status.ACTIVE && live.get().getLinkOfficer().getId().equals(linkOfficerEmployeeId)
                && live.get().getEffectiveFrom().equals(CombinedLeaveGroup.start(a)) && live.get().getEffectiveTo().equals(CombinedLeaveGroup.end(a))) return live.get();   // idempotent retry
        String summary = c.warnings().isEmpty() ? null : String.join(",", c.warnings());
        return create(a, officer, actor, remarks, acceptWarnings && summary != null, summary, live.orElse(null), "replaced by the Reporting/Forwarding Officer");
    }

    /** Ends {@code previous} (if any) as SUPERSEDED, then inserts the successor - the live-per-leave unique index requires that order. */
    private LeaveLinkOfficerAssignment create(LeaveApplication a, Employee officer, Employee actor, String remarks, boolean warningsAccepted, String summary,
                                              LeaveLinkOfficerAssignment previous, String supersedeReason) {
        if (previous != null) { previous.supersede(actor, supersedeReason); assignments.saveAndFlush(previous); }
        LeaveLinkOfficerAssignment n = assignments.saveAndFlush(new LeaveLinkOfficerAssignment(a, officer, actor, CombinedLeaveGroup.start(a), CombinedLeaveGroup.end(a), remarks, warningsAccepted, summary,
                previous == null ? null : previous.getId()));
        if (previous != null) { previous.linkSuccessor(n.getId()); assignments.saveAndFlush(previous); audit(previous.getId(), "SUPERSEDED", actor.getId(), supersedeReason + " by assignment " + n.getId()); }
        audit(n.getId(), "ASSIGNED", actor.getId(), "Link Officer " + officer.getEmployeeCode() + " for " + CombinedLeaveGroup.start(a) + ".." + CombinedLeaveGroup.end(a));
        intimate(n, a);
        return n;
    }

    /** Intimation is best effort and recorded; a delivery problem never blocks the leave workflow. Content carries no leave reason/type. */
    private void intimate(LeaveLinkOfficerAssignment n, LeaveApplication a) {
        Employee o = n.getLinkOfficer();
        String to = o.getOfficialEmail() != null && !o.getOfficialEmail().isBlank() ? o.getOfficialEmail() : o.getPersonalEmail();
        if (to == null || to.isBlank()) { n.intimated(Intimation.NO_ADDRESS); audit(n.getId(), "INTIMATION_FAILED", null, "no e-mail address on record"); return; }
        try {
            email.send(to, "HRMS: you are designated Link Officer",
                    "You have been designated Link Officer (work continuity) for " + a.getEmployee().getFullName() + " from " + n.getEffectiveFrom() + " to " + n.getEffectiveTo()
                            + ". Please acknowledge the assignment in HRMS. This does not give you any authority over leave, reporting or permissions.");
            n.intimated(Intimation.SENT); audit(n.getId(), "INTIMATED", null, "e-mail sent");
        } catch (RuntimeException ex) { n.intimated(Intimation.FAILED); audit(n.getId(), "INTIMATION_FAILED", null, "e-mail delivery failed"); }
        assignments.saveAndFlush(n);
    }

    // ---- acknowledgement (recorded, not a sanction prerequisite) ---------------------------------------------

    @Transactional
    public LeaveLinkOfficerAssignment acknowledge(Long assignmentId, Long actorEmployeeId, String remarks) {
        if (actorEmployeeId == null) throw rule("ACTOR_EMPLOYEE_REQUIRED");
        LeaveLinkOfficerAssignment n = assignments.findForUpdate(assignmentId).orElseThrow(() -> rule("LINK_OFFICER_ASSIGNMENT_NOT_FOUND"));
        if (!n.getLinkOfficer().getId().equals(actorEmployeeId)) throw new org.springframework.security.access.AccessDeniedException("Only the designated Link Officer may acknowledge this assignment");
        if (!n.isLive()) throw rule("LINK_OFFICER_ASSIGNMENT_ENDED");
        if (n.getAcknowledgedAt() != null) return n;
        n.acknowledge(remarks); assignments.saveAndFlush(n);
        audit(n.getId(), "ACKNOWLEDGED", actorEmployeeId, remarks);
        return n;
    }

    // ---- enforcement hooks called by the leave workflow ------------------------------------------------------

    /** Forwarding / sanction stage: leave > 3 days needs a valid (ACTIVE, covering the leave period) Link Officer. Acknowledgement is NOT required. */
    public void requireValidForLeave(LeaveApplication a) {
        if (!isRequiredFor(a)) return;
        var live = assignments.findLiveByLeave(CombinedLeaveGroup.leaderId(a));
        if (live.isEmpty()) throw rule("LINK_OFFICER_REQUIRED");
        LeaveLinkOfficerAssignment n = live.get();
        if (n.getStatus() != LeaveLinkOfficerAssignment.Status.ACTIVE) throw rule("LINK_OFFICER_REVALIDATION_REQUIRED");
        if (n.getEffectiveFrom().isAfter(CombinedLeaveGroup.start(a)) || n.getEffectiveTo().isBefore(CombinedLeaveGroup.end(a))) throw rule("LINK_OFFICER_REVALIDATION_REQUIRED");
    }

    /** Rejection / cancellation of the leave: the live assignment is CANCELLED (history kept). Idempotent. */
    @Transactional
    public void onLeaveEnded(LeaveApplication a, Employee actor, String reason) {
        assignments.findLiveByLeave(CombinedLeaveGroup.leaderId(a)).ifPresent(n -> {
            n.cancel(actor, reason); assignments.saveAndFlush(n);
            audit(n.getId(), "CANCELLED", actor == null ? null : actor.getId(), reason);
        });
    }

    /**
     * The leave period changed (curtailment / extension / shift) while an assignment is live. Curtailment (new period inside the old one) supersedes it with a
     * shorter successor for the same officer, acknowledgement carried. Extension/shift revalidates the same officer for the new period: still available ->
     * successor (intimated again, acknowledgement reset); otherwise the assignment is flagged REVALIDATION_REQUIRED and blocks sanction until replaced.
     */
    @Transactional
    public void onLeavePeriodChanged(LeaveApplication a, Employee actor) {
        var live = assignments.findLiveByLeave(CombinedLeaveGroup.leaderId(a));
        if (live.isEmpty()) return;
        LeaveLinkOfficerAssignment old = live.get();
        if (a.getStatus() == LeaveApplicationStatus.REJECTED || a.getStatus() == LeaveApplicationStatus.CANCELLED) { onLeaveEnded(a, actor, "leave " + a.getStatus()); return; }
        if (old.getEffectiveFrom().equals(CombinedLeaveGroup.start(a)) && old.getEffectiveTo().equals(CombinedLeaveGroup.end(a))) return;
        boolean curtailed = !CombinedLeaveGroup.start(a).isBefore(old.getEffectiveFrom()) && !CombinedLeaveGroup.end(a).isAfter(old.getEffectiveTo());
        Employee officer = old.getLinkOfficer();
        if (curtailed) {
            LeaveLinkOfficerAssignment n = create(a, officer, old.getSelectedBy(), old.getSelectedBy() == null ? null : "period curtailed", false, null, old, "leave period curtailed");
            n.carryAcknowledgement(old); assignments.saveAndFlush(n);
            return;
        }
        boolean stillAvailable = leaves.findConflictingForEmployees(List.of(officer.getId()), CombinedLeaveGroup.start(a), CombinedLeaveGroup.end(a), List.of(LeaveApplicationStatus.APPROVED)).isEmpty()
                && SupplementaryDisbursementService.isPayrollActive(officer);
        if (stillAvailable) create(a, officer, old.getSelectedBy(), "period extended - revalidated", false, null, old, "leave period extended/shifted; officer revalidated");
        else { old.requireRevalidation("leave period extended/shifted; officer no longer available"); assignments.saveAndFlush(old);
               audit(old.getId(), "REVALIDATION_REQUIRED", actor == null ? null : actor.getId(), "period " + CombinedLeaveGroup.start(a) + ".." + CombinedLeaveGroup.end(a)); }
    }

    // ---- views -----------------------------------------------------------------------------------------------

    public Optional<LeaveLinkOfficerAssignment> current(Long applicationId) { return assignments.findLiveByLeave(applicationId); }
    public List<LeaveLinkOfficerAssignment> history(Long applicationId) { return assignments.findByLeaveApplicationIdOrderByIdAsc(applicationId); }
    public List<LeaveLinkOfficerEvent> auditTrail(Long applicationId) {
        List<Long> ids = history(applicationId).stream().map(LeaveLinkOfficerAssignment::getId).toList();
        return ids.isEmpty() ? List.of() : events.findByAssignmentIdInOrderByIdAsc(ids);
    }
    public List<LeaveLinkOfficerAssignment> assignmentsFor(Long linkOfficerEmployeeId) { return assignments.findLiveForOfficer(linkOfficerEmployeeId); }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private void audit(Long assignmentId, String type, Long actorId, String detail) { events.save(new LeaveLinkOfficerEvent(assignmentId, type, actorId, detail)); }
    private void requireAssignee(LeaveApplication a, Long actorId) {
        if (actorId == null || a.getCurrentAssignedTo() == null || !a.getCurrentAssignedTo().getId().equals(actorId))
            throw new org.springframework.security.access.AccessDeniedException("Only the Reporting/Forwarding Officer currently holding this application may select a Link Officer");
    }
    private void requireOpenForSelection(LeaveApplication a) { if (a.getStatus() != LeaveApplicationStatus.PENDING_APPROVAL) throw rule("LINK_OFFICER_SELECTION_NOT_OPEN"); }
    private static Collection<EmployeeStatus> inServiceStatuses() { return EnumSet.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION); }
    private BusinessRuleViolationException rule(String code) { return new BusinessRuleViolationException(code); }
}

