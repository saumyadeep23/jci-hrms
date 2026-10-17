package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LtcActionHistoryEntry;
import in.gov.jci.hrms.dto.LtcApplicationRequest;
import in.gov.jci.hrms.dto.LtcApplicationResponse;
import in.gov.jci.hrms.dto.LtcHandoffStatusResponse;
import in.gov.jci.hrms.dto.LtcJourneyLegRequest;
import in.gov.jci.hrms.dto.LtcJourneyLegResponse;
import in.gov.jci.hrms.dto.LtcWithdrawalRequest;
import in.gov.jci.hrms.dto.LtcWithdrawalResponse;
import in.gov.jci.hrms.dto.LtcWorkflowActionRequest;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LtcApplicationService;
import in.gov.jci.hrms.service.LtcHandoffService;
import in.gov.jci.hrms.service.LtcJourneyLegService;
import in.gov.jci.hrms.service.LtcWithdrawalService;
import in.gov.jci.hrms.service.LtcWorkflowService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * LTC-3 + LTC-5 combined REST controller.
 *
 * <p>Employee portal paths under /api/v1/ltc/portal:
 * <ul>
 *   <li>POST   /employee/{employeeCode}/applications           — create draft</li>
 *   <li>PUT    /employee/{employeeCode}/applications/{id}      — update draft</li>
 *   <li>GET    /employee/{employeeCode}/applications           — my applications</li>
 *   <li>POST   /employee/{employeeCode}/applications/{id}/submit    — submit</li>
 *   <li>POST   /employee/{employeeCode}/applications/{id}/resubmit  — resubmit after RETURNED</li>
 * </ul>
 *
 * <p>HR Workbench paths under /api/v1/ltc/workbench:
 * <ul>
 *   <li>GET    /queue                    — pending queue (SUBMITTED + UNDER_SCRUTINY + RECOMMENDED)</li>
 *   <li>GET    /applications/{id}        — single application view</li>
 *   <li>GET    /applications/{id}/history — immutable action history</li>
 *   <li>POST   /applications/{id}/take-up-scrutiny</li>
 *   <li>POST   /applications/{id}/return</li>
 *   <li>POST   /applications/{id}/recommend</li>
 *   <li>POST   /applications/{id}/sanction</li>
 *   <li>POST   /applications/{id}/reject</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/ltc")
public class LtcApplicationController {

    private final LtcApplicationService applicationService;
    private final LtcWorkflowService workflowService;
    private final LtcWithdrawalService withdrawalService;
    private final LtcHandoffService handoffService;
    private final LtcJourneyLegService journeyLegService;
    private final RbacSecurity rbac;

    public LtcApplicationController(
            LtcApplicationService applicationService,
            LtcWorkflowService workflowService,
            LtcWithdrawalService withdrawalService,
            LtcHandoffService handoffService,
            LtcJourneyLegService journeyLegService,
            RbacSecurity rbac) {
        this.applicationService = applicationService;
        this.workflowService = workflowService;
        this.withdrawalService = withdrawalService;
        this.handoffService = handoffService;
        this.journeyLegService = journeyLegService;
        this.rbac = rbac;
    }

    // ============================================================
    // Employee portal (self-service)
    // ============================================================

    /** Create a DRAFT application. Employee must be authenticated and employeeCode must match their own. */
    @PostMapping("/portal/employee/{employeeCode}/applications")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<LtcApplicationResponse> createDraft(
            @PathVariable String employeeCode,
            @RequestBody LtcApplicationRequest req,
            Authentication auth) {
        return ResponseEntity.ok(applicationService.createDraft(req, employeeCode));
    }

    /** Update a DRAFT application. */
    @PutMapping("/portal/employee/{employeeCode}/applications/{id}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<LtcApplicationResponse> updateDraft(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            @RequestBody LtcApplicationRequest req,
            Authentication auth) {
        return ResponseEntity.ok(applicationService.updateDraft(id, req, employeeCode));
    }

    /** List all applications for this employee (any status, newest first). */
    @GetMapping("/portal/employee/{employeeCode}/applications")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<LtcApplicationResponse>> getMyApplications(
            @PathVariable String employeeCode,
            Authentication auth) {
        return ResponseEntity.ok(applicationService.getMyApplications(employeeCode));
    }

    /** Submit the DRAFT application. Idempotency-Key header prevents double-submit. */
    @PostMapping("/portal/employee/{employeeCode}/applications/{id}/submit")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<LtcApplicationResponse> submit(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Authentication auth) {
        return ResponseEntity.ok(applicationService.submit(id, employeeCode, idempotencyKey));
    }

    /** Resubmit a RETURNED application. */
    @PostMapping("/portal/employee/{employeeCode}/applications/{id}/resubmit")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<LtcApplicationResponse> resubmit(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            @RequestBody(required = false) LtcWorkflowActionRequest body,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Authentication auth) {
        String remarks = body != null ? body.reason() : null;
        return ResponseEntity.ok(applicationService.resubmit(id, employeeCode, remarks, idempotencyKey));
    }

    // ============================================================
    // Journey legs (multi-modal itinerary) — employee portal
    // ============================================================

    @GetMapping("/portal/employee/{employeeCode}/applications/{id}/legs")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<LtcJourneyLegResponse>> listLegs(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.listLegs(id));
    }

    @PostMapping("/portal/employee/{employeeCode}/applications/{id}/legs")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<LtcJourneyLegResponse>> addLeg(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestBody LtcJourneyLegRequest req, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.addLeg(id, employeeCode, req));
    }

    @PutMapping("/portal/employee/{employeeCode}/applications/{id}/legs/{legId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<LtcJourneyLegResponse>> updateLeg(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long legId,
            @RequestBody LtcJourneyLegRequest req, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.updateLeg(id, legId, employeeCode, req));
    }

    @DeleteMapping("/portal/employee/{employeeCode}/applications/{id}/legs/{legId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<LtcJourneyLegResponse>> removeLeg(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long legId,
            Authentication auth) {
        return ResponseEntity.ok(journeyLegService.removeLeg(id, legId, employeeCode));
    }

    @PostMapping("/portal/employee/{employeeCode}/applications/{id}/legs/reorder")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<LtcJourneyLegResponse>> reorderLegs(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestBody List<Long> orderedLegIds, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.reorderLegs(id, employeeCode, orderedLegIds));
    }

    // ============================================================
    // HR Workbench
    // ============================================================

    /** Pending workbench queue: SUBMITTED + UNDER_SCRUTINY + RECOMMENDED. */
    @GetMapping("/workbench/queue")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_VIEW + "')")
    public ResponseEntity<List<LtcApplicationResponse>> getWorkbenchQueue(Authentication auth) {
        return ResponseEntity.ok(workflowService.getWorkbenchQueue());
    }

    /** View any single application (HR read path). */
    @GetMapping("/workbench/applications/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_VIEW + "')")
    public ResponseEntity<LtcApplicationResponse> getApplication(
            @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(workflowService.getApplication(id));
    }

    /** Immutable workflow history for an application. */
    @GetMapping("/workbench/applications/{id}/history")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_VIEW + "')")
    public ResponseEntity<List<LtcActionHistoryEntry>> getHistory(
            @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(workflowService.getApplicationHistory(id));
    }

    /** Journey legs with per-leg TA/DA entitlement, for HR to review every leg before sanction. */
    @GetMapping("/workbench/applications/{id}/legs")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_VIEW + "')")
    public ResponseEntity<List<LtcJourneyLegResponse>> getApplicationLegs(
            @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.listLegs(id));
    }

    /** Take up scrutiny (SUBMITTED → UNDER_SCRUTINY). Role enforced in service. */
    @PostMapping("/workbench/applications/{id}/take-up-scrutiny")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_SCRUTINIZE + "')")
    public ResponseEntity<LtcApplicationResponse> takeUpScrutiny(
            @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(workflowService.takeUpScrutiny(id, auth));
    }

    /** Return with reason (UNDER_SCRUTINY → RETURNED). Role enforced in service. */
    @PostMapping("/workbench/applications/{id}/return")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_SCRUTINIZE + "')")
    public ResponseEntity<LtcApplicationResponse> returnApplication(
            @PathVariable Long id,
            @RequestBody LtcWorkflowActionRequest body,
            Authentication auth) {
        return ResponseEntity.ok(workflowService.returnApplication(id, body.reason(), auth));
    }

    /** Recommend (UNDER_SCRUTINY → RECOMMENDED). Role enforced in service. */
    @PostMapping("/workbench/applications/{id}/recommend")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_SCRUTINIZE + "')")
    public ResponseEntity<LtcApplicationResponse> recommend(
            @PathVariable Long id,
            @RequestBody(required = false) LtcWorkflowActionRequest body,
            Authentication auth) {
        String remarks = body != null ? body.reason() : null;
        return ResponseEntity.ok(workflowService.recommendApplication(id, remarks, auth));
    }

    /** Sanction (RECOMMENDED → SANCTIONED). Role enforced in service. Pre-sanction revalidation done in service. */
    @PostMapping("/workbench/applications/{id}/sanction")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_SANCTION + "')")
    public ResponseEntity<LtcApplicationResponse> sanction(
            @PathVariable Long id,
            @RequestBody(required = false) LtcWorkflowActionRequest body,
            Authentication auth) {
        String remarks = body != null ? body.reason() : null;
        return ResponseEntity.ok(workflowService.sanctionApplication(id, remarks, auth));
    }

    /** Reject (RECOMMENDED → REJECTED). Role enforced in service. */
    @PostMapping("/workbench/applications/{id}/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_SANCTION + "')")
    public ResponseEntity<LtcApplicationResponse> reject(
            @PathVariable Long id,
            @RequestBody(required = false) LtcWorkflowActionRequest body,
            Authentication auth) {
        String remarks = body != null ? body.reason() : null;
        return ResponseEntity.ok(workflowService.rejectApplication(id, remarks, auth));
    }

    // ============================================================
    // LTC-7: Withdrawal (employee self-service)
    // ============================================================

    /**
     * Request withdrawal of an application (pre- or post-sanction).
     * Pre-sanction: auto-approved, entitlement released immediately.
     * Post-sanction: creates pending approval request for HR.
     */
    @PostMapping("/portal/employee/{employeeCode}/applications/{id}/withdraw")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_WITHDRAW + "', #employeeCode)")
    public ResponseEntity<LtcApplicationResponse> requestWithdrawal(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            @RequestBody LtcWithdrawalRequest body,
            Authentication auth) {
        return ResponseEntity.ok(withdrawalService.requestWithdrawal(id, employeeCode, body, auth));
    }

    // ============================================================
    // LTC-7: Withdrawal queue + approval (HR Workbench)
    // ============================================================

    /** Pending post-sanction withdrawal requests waiting for HR review. */
    @GetMapping("/workbench/withdrawals/queue")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_WITHDRAW_APPROVE + "')")
    public ResponseEntity<List<LtcWithdrawalResponse>> getWithdrawalQueue(Authentication auth) {
        return ResponseEntity.ok(withdrawalService.getWithdrawalQueue());
    }

    /** List all withdrawal records for an application. */
    @GetMapping("/workbench/applications/{id}/withdrawals")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_VIEW + "')")
    public ResponseEntity<List<LtcWithdrawalResponse>> getApplicationWithdrawals(
            @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(withdrawalService.getWithdrawalsForApplication(id));
    }

    /** Approve a post-sanction withdrawal (HR). */
    @PostMapping("/workbench/applications/{id}/withdrawal/approve")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_WITHDRAW_APPROVE + "')")
    public ResponseEntity<LtcApplicationResponse> approveWithdrawal(
            @PathVariable Long id,
            @RequestBody(required = false) LtcWorkflowActionRequest body,
            Authentication auth) {
        String remarks = body != null ? body.reason() : null;
        return ResponseEntity.ok(withdrawalService.reviewWithdrawal(id, true, remarks, auth));
    }

    /** Reject a post-sanction withdrawal (HR). */
    @PostMapping("/workbench/applications/{id}/withdrawal/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_WITHDRAW_APPROVE + "')")
    public ResponseEntity<LtcApplicationResponse> rejectWithdrawal(
            @PathVariable Long id,
            @RequestBody(required = false) LtcWorkflowActionRequest body,
            Authentication auth) {
        String remarks = body != null ? body.reason() : null;
        return ResponseEntity.ok(withdrawalService.reviewWithdrawal(id, false, remarks, auth));
    }

    // ============================================================
    // LTC-8: Handoff status
    // ============================================================

    /** Get Service Book + TA/DA handoff status for a sanctioned application. */
    @GetMapping("/workbench/applications/{id}/handoff-status")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_APPLICATION_VIEW + "')")
    public ResponseEntity<LtcHandoffStatusResponse> getHandoffStatus(
            @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(handoffService.getHandoffStatus(id));
    }

    /** Employee portal: view handoff status for own application. */
    @GetMapping("/portal/employee/{employeeCode}/applications/{id}/handoff-status")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.LTC_APPLICATION_SUBMIT + "', #employeeCode)")
    public ResponseEntity<LtcHandoffStatusResponse> getHandoffStatusPortal(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            Authentication auth) {
        return ResponseEntity.ok(handoffService.getHandoffStatus(id));
    }
}
