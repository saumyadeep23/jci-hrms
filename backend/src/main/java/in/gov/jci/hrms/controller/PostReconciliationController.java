package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ReconciliationApprovalDto;
import in.gov.jci.hrms.dto.ReconciliationClearanceSubmitDto;
import in.gov.jci.hrms.dto.ReconciliationDraftDto;
import in.gov.jci.hrms.dto.ReconciliationEvidenceDto;
import in.gov.jci.hrms.dto.ReconciliationEvidenceResponse;
import in.gov.jci.hrms.dto.ReconciliationHoldSubmitDto;
import in.gov.jci.hrms.dto.ReconciliationRequestResponse;
import in.gov.jci.hrms.entity.ReconciliationRequestStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PostReconciliationService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

/**
 * POST-04 Reconciliation Change Request and FROZEN Post Workflow.
 *
 * <p>Security model (all checks via {@code @rbac.hasPostManagementPermission}, HO/ALL_JCI scope):
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS): POST_REQUEST_SUBMIT (draft, submitHold, submitClearance),
 *       POST_REQUEST_WITHDRAW, POST_REQUEST_VIEW, POST_AUDIT_VIEW</li>
 *   <li>Checker (HR_ADMIN): POST_REQUEST_APPROVE + POST_FREEZE (approveHold, rejectHold),
 *       POST_REQUEST_APPROVE + POST_UNFREEZE (approveClearance, rejectClearance),
 *       POST_REQUEST_VIEW, POST_AUDIT_VIEW</li>
 *   <li>Read-only (AUDITOR): POST_REQUEST_VIEW, POST_AUDIT_VIEW — no write actions</li>
 *   <li>DIRECTOR/CMD: POST_REQUEST_VIEW only (no workflow actions)</li>
 *   <li>HR_ADMIN_EST / HR_MAKER_EST: no access</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/recon-requests")
public class PostReconciliationController {

    private final PostReconciliationService service;

    public PostReconciliationController(PostReconciliationService service) {
        this.service = service;
    }

    // ----------------------------------------------------------------- Maker: create draft

    @PostMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
    public ResponseEntity<ReconciliationRequestResponse> createDraft(
            @Valid @RequestBody ReconciliationDraftDto dto,
            Authentication authentication) {
        ReconciliationRequestResponse created =
                service.createDraft(dto, SecurityUtils.currentUsername(authentication));
        return ResponseEntity
                .created(URI.create("/api/v1/recon-requests/" + created.id()))
                .body(created);
    }

    // ----------------------------------------------------------------- Maker: submit hold

    @PostMapping("/{id}/submit-hold")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
    public ReconciliationRequestResponse submitHold(
            @PathVariable Long id,
            @Valid @RequestBody ReconciliationHoldSubmitDto dto,
            Authentication authentication) {
        return service.submitHold(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: approve hold → FROZEN

    @PostMapping("/{id}/approve-hold")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
                  "@rbac.hasPostManagementPermission(authentication, 'POST_FREEZE')")
    public ReconciliationRequestResponse approveHold(
            @PathVariable Long id,
            @RequestBody ReconciliationApprovalDto dto,
            Authentication authentication) {
        return service.approveHold(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: reject hold

    @PostMapping("/{id}/reject-hold")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
                  "@rbac.hasPostManagementPermission(authentication, 'POST_FREEZE')")
    public ReconciliationRequestResponse rejectHold(
            @PathVariable Long id,
            @RequestBody ReconciliationApprovalDto dto,
            Authentication authentication) {
        return service.rejectHold(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Maker: submit clearance

    @PostMapping("/{id}/submit-clearance")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
    public ReconciliationRequestResponse submitClearance(
            @PathVariable Long id,
            @Valid @RequestBody ReconciliationClearanceSubmitDto dto,
            Authentication authentication) {
        return service.submitClearance(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: approve clearance → OCCUPIED/VACANT

    @PostMapping("/{id}/approve-clearance")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
                  "@rbac.hasPostManagementPermission(authentication, 'POST_UNFREEZE')")
    public ReconciliationRequestResponse approveClearance(
            @PathVariable Long id,
            @RequestBody ReconciliationApprovalDto dto,
            Authentication authentication) {
        return service.approveClearance(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: reject clearance → back to HOLD_APPROVED

    @PostMapping("/{id}/reject-clearance")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
                  "@rbac.hasPostManagementPermission(authentication, 'POST_UNFREEZE')")
    public ReconciliationRequestResponse rejectClearance(
            @PathVariable Long id,
            @RequestBody ReconciliationApprovalDto dto,
            Authentication authentication) {
        return service.rejectClearance(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Maker: withdraw

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_WITHDRAW')")
    public ReconciliationRequestResponse withdraw(
            @PathVariable Long id,
            Authentication authentication) {
        return service.withdraw(id, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Evidence

    @PostMapping("/{id}/evidence")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
    public ResponseEntity<ReconciliationEvidenceResponse> addEvidence(
            @PathVariable Long id,
            @Valid @RequestBody ReconciliationEvidenceDto dto,
            Authentication authentication) {
        ReconciliationEvidenceResponse created =
                service.addEvidence(id, dto, SecurityUtils.currentUsername(authentication));
        return ResponseEntity
                .created(URI.create("/api/v1/recon-requests/" + id + "/evidence/" + created.id()))
                .body(created);
    }

    @GetMapping("/{id}/evidence")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public List<ReconciliationEvidenceResponse> listEvidence(@PathVariable Long id) {
        return service.listEvidence(id);
    }

    // ----------------------------------------------------------------- Reads

    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public Page<ReconciliationRequestResponse> list(
            @RequestParam(required = false) ReconciliationRequestStatus status,
            @RequestParam(required = false) Long postId,
            @RequestParam(required = false) String submittedBy,
            Pageable pageable) {
        return service.list(status, postId, submittedBy, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public ReconciliationRequestResponse getById(@PathVariable Long id) {
        return service.getById(id);
    }

    @GetMapping("/by-number")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public ReconciliationRequestResponse getByRequestNumber(@RequestParam String requestNumber) {
        return service.getByRequestNumber(requestNumber);
    }

    @GetMapping("/reports/summary")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REPORT_VIEW')")
    public ResponseEntity<byte[]> summaryReport() {
        byte[] data = service.generateSummaryReportCsv();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"reconciliation-summary-" + LocalDate.now() + ".csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .contentLength(data.length)
                .body(data);
    }
}
