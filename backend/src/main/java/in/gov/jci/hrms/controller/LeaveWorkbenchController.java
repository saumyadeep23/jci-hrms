package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveLinkOfficerAssignment;
import in.gov.jci.hrms.entity.LeaveLinkOfficerEvent;
import in.gov.jci.hrms.entity.LeaveWorkflowStage;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LeaveLinkOfficerService;
import in.gov.jci.hrms.service.LeaveWorkbenchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Leave Sanction/Forwarding Workbench (assignee inbox) and Link Officer API.
 *
 * <p>The inbox lists only what the AUTHENTICATED employee currently holds; the employee is always resolved from the principal, never from the request.
 * Link Officer selection is an explicit act of the Reporting/Forwarding Officer holding the application. A Link Officer is not part of the route and gains no
 * authority: the endpoints below never touch routing, assignee or sanction state.
 */
@RestController
@RequestMapping("/api/v1/leave-workbench")
public class LeaveWorkbenchController {
    private final LeaveWorkbenchService workbench;
    private final LeaveLinkOfficerService linkOfficers;

    public LeaveWorkbenchController(LeaveWorkbenchService workbench, LeaveLinkOfficerService linkOfficers) { this.workbench = workbench; this.linkOfficers = linkOfficers; }

    public record SelectRequest(@NotNull Long linkOfficerEmployeeId, String remarks, boolean acceptWarnings) {}
    public record AcknowledgeRequest(String remarks) {}
    public record AssignmentResponse(Long id, Long leaveApplicationId, Long linkOfficerEmployeeId, String linkOfficerName, Long selectedByEmployeeId, LocalDate effectiveFrom,
                                     LocalDate effectiveTo, String status, String intimationStatus, Instant intimatedAt, Instant acknowledgedAt, String conflictSummary,
                                     Long supersedesId, Long supersededById, String endReason) {
        static AssignmentResponse of(LeaveLinkOfficerAssignment a) {
            return new AssignmentResponse(a.getId(), a.getLeaveApplication().getId(), a.getLinkOfficer().getId(), a.getLinkOfficer().getFullName(), a.getSelectedBy().getId(), a.getEffectiveFrom(),
                    a.getEffectiveTo(), a.getStatus().name(), a.getIntimationStatus().name(), a.getIntimatedAt(), a.getAcknowledgedAt(), a.getConflictSummary(), a.getSupersedesId(),
                    a.getSupersededById(), a.getEndReason());
        }
    }
    public record AuditEvent(Long assignmentId, String eventType, Long actorEmployeeId, String detail, Instant at) {
        static AuditEvent of(LeaveLinkOfficerEvent e) { return new AuditEvent(e.getAssignmentId(), e.getEventType(), e.getActorEmployeeId(), e.getDetail(), e.getCreatedAt()); }
    }
    public record History(List<AssignmentResponse> assignments, List<AuditEvent> events) {}

    // ---- assignee inbox --------------------------------------------------------------------------------------

    @GetMapping("/inbox")
    @PreAuthorize("isAuthenticated()")
    public Page<LeaveWorkbenchService.InboxItem> inbox(Authentication auth,
            @RequestParam(required = false) String leaveType, @RequestParam(required = false) LeaveWorkflowStage stage,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String search, @RequestParam(required = false) Boolean linkOfficerMissing,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) String sortBy, @RequestParam(defaultValue = "false") boolean descending) {
        return workbench.inbox(SecurityUtils.currentEmployeeId(auth), new LeaveWorkbenchService.InboxFilter(leaveType, stage, from, to, search, linkOfficerMissing), page, size, sortBy, descending);
    }

    @GetMapping("/inbox/counts")
    @PreAuthorize("isAuthenticated()")
    public LeaveWorkbenchService.InboxCounts counts(Authentication auth) { return workbench.counts(SecurityUtils.currentEmployeeId(auth)); }

    @GetMapping("/outbox")
    @PreAuthorize("isAuthenticated()")
    public List<LeaveWorkbenchService.OutboxItem> outbox(Authentication auth) { return workbench.outbox(SecurityUtils.currentEmployeeId(auth)); }

    // ---- Link Officer (Reporting/Forwarding Officer side) ---------------------------------------------------

    @GetMapping("/leaves/{id}/link-officer/candidates")
    @PreAuthorize("@leaveSec.isCurrentAssignee(authentication, #id)")
    public List<LeaveLinkOfficerService.Candidate> candidates(@PathVariable Long id, Authentication auth) { return linkOfficers.candidates(id, SecurityUtils.currentEmployeeId(auth)); }

    @PostMapping("/leaves/{id}/link-officer")
    @PreAuthorize("@leaveSec.isCurrentAssignee(authentication, #id)")
    public AssignmentResponse select(@PathVariable Long id, @Valid @RequestBody SelectRequest r, Authentication auth) {
        return AssignmentResponse.of(linkOfficers.select(id, r.linkOfficerEmployeeId(), r.remarks(), r.acceptWarnings(), SecurityUtils.currentEmployeeId(auth)));
    }

    @GetMapping("/leaves/{id}/link-officer")
    @PreAuthorize("hasRole('HR_ADMIN') or @leaveSec.isSelf(authentication, #id) or @leaveSec.isCurrentAssignee(authentication, #id)")
    public AssignmentResponse current(@PathVariable Long id) {
        return linkOfficers.current(id).map(AssignmentResponse::of).orElseThrow(() -> new in.gov.jci.hrms.exception.BusinessRuleViolationException("LINK_OFFICER_NOT_ASSIGNED"));
    }

    @GetMapping("/leaves/{id}/link-officer/history")
    @PreAuthorize("hasRole('HR_ADMIN') or @leaveSec.isSelf(authentication, #id) or @leaveSec.isCurrentAssignee(authentication, #id)")
    public History history(@PathVariable Long id) {
        return new History(linkOfficers.history(id).stream().map(AssignmentResponse::of).toList(), linkOfficers.auditTrail(id).stream().map(AuditEvent::of).toList());
    }

    // ---- Link Officer (designated officer side): identity from the principal --------------------------------

    @GetMapping("/link-officer/assignments/mine")
    @PreAuthorize("isAuthenticated()")
    public List<AssignmentResponse> mine(Authentication auth) { return linkOfficers.assignmentsFor(SecurityUtils.currentEmployeeId(auth)).stream().map(AssignmentResponse::of).toList(); }

    @PostMapping("/link-officer/assignments/{assignmentId}/acknowledge")
    @PreAuthorize("isAuthenticated()")
    public AssignmentResponse acknowledge(@PathVariable Long assignmentId, @RequestBody(required = false) AcknowledgeRequest r, Authentication auth) {
        return AssignmentResponse.of(linkOfficers.acknowledge(assignmentId, SecurityUtils.currentEmployeeId(auth), r == null ? null : r.remarks()));
    }
}
