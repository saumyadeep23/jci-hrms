package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.LatePenaltyReversalEvent;
import in.gov.jci.hrms.entity.LatePenaltyReversalRequest;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LatePenaltyCondonationService;
import in.gov.jci.hrms.service.LatePenaltyCondonationService.Authority;
import in.gov.jci.hrms.service.LatePenaltyCondonationService.PenaltyRow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Late-attendance CL penalty condonation and administrative correction. Every decision is DB-backed RBAC (granular permissions resolved in scope of the
 * EMPLOYEE the penalty belongs to); there is no role-name shortcut, and the caller identity always comes from the principal, never the request.
 */
@RestController
@RequestMapping("/api/v1/attendance/late-penalties")
public class LatePenaltyController {
    private static final String ANY_ADMIN = "@rbac.hasPermission(authentication, 'ATTENDANCE_LATE_CONDONATION_VIEW') or @rbac.hasPermission(authentication, 'ATTENDANCE_LATE_CONDONATION_APPROVE') "
            + "or @rbac.hasPermission(authentication, 'ATTENDANCE_CL_PENALTY_REVERSE')";

    private final LatePenaltyCondonationService service;
    private final RbacSecurity rbac;

    public LatePenaltyController(LatePenaltyCondonationService service, RbacSecurity rbac) { this.service = service; this.rbac = rbac; }

    public record CondonationRequest(@NotNull Long employeeId, @NotNull LocalDate attendanceDate, @NotNull @Size(min = 5, max = 500) String reason) {}
    public record DecisionRequest(boolean approve, @Size(max = 500) String remarks) {}
    public record CorrectionRequest(@NotNull @Size(min = 5, max = 500) String reason) {}
    public record ActionResult(Long requestId, String requestType, String status, Long penaltyLedgerEntryId, Long reversalLedgerEntryId, Long decidedBy, Instant decidedAt) {
        static ActionResult of(LatePenaltyReversalRequest r) {
            return new ActionResult(r.getId(), r.getRequestType().name(), r.getStatus().name(), r.getOriginalLedgerEntry().getId(),
                    r.getReversalLedgerEntry() == null ? null : r.getReversalLedgerEntry().getId(), r.getDecidedBy() == null ? null : r.getDecidedBy().getId(), r.getDecidedAt());
        }
    }
    public record EventView(String eventType, Long actorEmployeeId, String detail, Instant at) {}

    /** The caller's RBAC decisions per target employee (each permission resolved once per employee per request). */
    private Authority authority(Authentication auth) {
        return new Authority() {
            private final Map<String, Boolean> cache = new HashMap<>();
            private boolean has(String permission, Long employeeId) { return cache.computeIfAbsent(permission + "|" + employeeId, k -> rbac.hasPermissionInScope(auth, permission, employeeId)); }
            public boolean canView(Long e) { return has(RbacPermission.ATTENDANCE_LATE_CONDONATION_VIEW, e) || has(RbacPermission.ATTENDANCE_LATE_CONDONATION_APPROVE, e) || has(RbacPermission.ATTENDANCE_CL_PENALTY_REVERSE, e); }
            public boolean canRequestFor(Long e) { return has(RbacPermission.ATTENDANCE_LATE_CONDONATION_REQUEST, e); }
            public boolean canDecide(Long e) { return has(RbacPermission.ATTENDANCE_LATE_CONDONATION_APPROVE, e); }
            public boolean canReverse(Long e) { return has(RbacPermission.ATTENDANCE_CL_PENALTY_REVERSE, e); }
        };
    }

    // ---- employee (ESS) --------------------------------------------------------------------------------------

    @GetMapping("/mine")
    @PreAuthorize("isAuthenticated()")
    public List<PenaltyRow> mine(Authentication auth, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.mine(SecurityUtils.currentEmployeeId(auth), from, to);
    }

    @PostMapping("/condonation-requests")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ActionResult> request(@Valid @RequestBody CondonationRequest body, Authentication auth) {
        Long caller = SecurityUtils.currentEmployeeId(auth);
        boolean onBehalf = !body.employeeId().equals(caller) && rbac.hasPermissionInScope(auth, RbacPermission.ATTENDANCE_LATE_CONDONATION_REQUEST, body.employeeId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ActionResult.of(service.requestCondonation(body.employeeId(), body.attendanceDate(), body.reason(), caller, onBehalf)));
    }

    /** Pending condonation requests routed to the caller as designated approver (reporting / forwarding authority). */
    @GetMapping("/awaiting-my-decision")
    @PreAuthorize("isAuthenticated()")
    public List<PenaltyRow> awaiting(Authentication auth) { return service.awaitingDecisionOf(SecurityUtils.currentEmployeeId(auth)); }

    // ---- competent authority / HR ---------------------------------------------------------------------------

    @GetMapping("/queue")
    @PreAuthorize(ANY_ADMIN)
    public List<PenaltyRow> queue(Authentication auth, @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String status, @RequestParam(required = false) String type) {
        return service.queue(employeeId, from, to, status, type, SecurityUtils.currentEmployeeId(auth), authority(auth));
    }

    @PatchMapping("/condonation-requests/{id}/decision")
    @PreAuthorize("isAuthenticated()")
    public ActionResult decide(@PathVariable Long id, @Valid @RequestBody DecisionRequest body, Authentication auth) {
        Long employeeId = service.employeeIdOfRequest(id);
        boolean holds = rbac.hasPermissionInScope(auth, RbacPermission.ATTENDANCE_LATE_CONDONATION_APPROVE, employeeId);
        return ActionResult.of(service.decide(id, body.approve(), body.remarks(), SecurityUtils.currentEmployeeId(auth), holds));
    }

    @PostMapping("/{penaltyLedgerEntryId}/administrative-correction")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_CL_PENALTY_REVERSE')")
    public ResponseEntity<ActionResult> correct(@PathVariable Long penaltyLedgerEntryId, @Valid @RequestBody CorrectionRequest body, Authentication auth) {
        Long employeeId = service.employeeIdOfPenalty(penaltyLedgerEntryId);
        if (!rbac.hasPermissionInScope(auth, RbacPermission.ATTENDANCE_CL_PENALTY_REVERSE, employeeId)) {
            throw new AccessDeniedException("Administrative correction is not permitted for this employee's scope");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(ActionResult.of(service.administrativeCorrection(penaltyLedgerEntryId, body.reason(), SecurityUtils.currentEmployeeId(auth))));
    }

    @GetMapping("/condonation-requests/{id}/events")
    @PreAuthorize(ANY_ADMIN)
    public List<EventView> events(@PathVariable Long id, Authentication auth) {
        if (!authority(auth).canView(service.employeeIdOfRequest(id))) throw new AccessDeniedException("Not permitted for this employee's scope");
        return service.eventsOf(id).stream().map((LatePenaltyReversalEvent e) -> new EventView(e.getEventType(), e.getActorEmployeeId(), e.getDetail(), e.getCreatedAt())).toList();
    }
}
