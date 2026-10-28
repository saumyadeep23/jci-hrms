package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BasBatchCancelRequest;
import in.gov.jci.hrms.dto.BasBatchRejectRequest;
import in.gov.jci.hrms.dto.BasBatchRollbackRequest;
import in.gov.jci.hrms.dto.BasBatchSubmitRequest;
import in.gov.jci.hrms.dto.BasBothPunchCorrectionRequest;
import in.gov.jci.hrms.dto.BasImportAcceptedResult;
import in.gov.jci.hrms.dto.BasManualPunchRequest;
import in.gov.jci.hrms.dto.BasPendingResolutionRequest;
import in.gov.jci.hrms.dto.BasRowCorrectionRequest;
import in.gov.jci.hrms.dto.BasRowDispositionRequest;
import in.gov.jci.hrms.dto.BasBulkCorrectionRequest;
import in.gov.jci.hrms.dto.BasBulkDispositionRequest;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.BasLogImportService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * BAS Import Review &amp; Reconciliation: upload, staged-row review, manual correction/disposition,
 * submit, approve/reject, apply, cancel, and rollback. Permissions are enforced per endpoint -
 * BAS_IMPORT_PREPARE covers upload/review/submit/cancel (HR_ADMIN_PERS, HR_ADMIN_EST, HR_ADMIN,
 * SYSTEM_ADMIN); BAS_IMPORT_APPROVE covers approve/reject/apply/rollback (HR_ADMIN, SYSTEM_ADMIN
 * only). Self-approval by the same HR_ADMIN who prepared a batch is explicitly allowed.
 */
@RestController
@RequestMapping("/api/attendance/bas-log-import")
public class BasLogImportController {
    private final BasLogImportService service;
    private final RbacSecurity rbac;

    public BasLogImportController(BasLogImportService service, RbacSecurity rbac) {
        this.service = service;
        this.rbac = rbac;
    }

    /** Returns immediately with a batch id once the workbook has been READ; staging runs as a background job - poll {@code /batches/{id}/progress}. */
    @PostMapping(value = "/upload", consumes = "multipart/form-data")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public BasImportAcceptedResult upload(@RequestPart("file") MultipartFile file, Authentication authentication) {
        return service.acceptUpload(file, SecurityUtils.currentEmployeeId(authentication));
    }

    @GetMapping("/batches/{id}/progress")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_VIEW')")
    public Map<String, Object> progress(@PathVariable Long id) {
        return service.progress(id);
    }

    @PostMapping("/manual-punch")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public ResponseEntity<Void> manualPunch(@Valid @RequestBody BasManualPunchRequest request, Authentication authentication) {
        service.addManualPunch(request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/pending/{rowId}/resolve")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public ResponseEntity<Void> resolve(@PathVariable Long rowId, @Valid @RequestBody BasPendingResolutionRequest request, Authentication authentication) {
        service.resolvePending(rowId, request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/batches")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_VIEW')")
    public List<Map<String, Object>> batches() { return service.batches(); }

    /** status defaults to PENDING_CLASSIFICATION (the pending-date queue); pass SKIPPED/IMPORTED/RESOLVED/ALL with a batchId for a batch's post-apply row history. */
    @GetMapping("/rows")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_VIEW')")
    public List<Map<String, Object>> rows(@RequestParam(required = false) Long batchId,
                                           @RequestParam(required = false, defaultValue = "PENDING_CLASSIFICATION") String status,
                                           @RequestParam(required = false) String search,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                           @RequestParam(required = false) String resolutionType) {
        return service.rows(batchId, status, search, dateFrom, dateTo, resolutionType);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // review & reconciliation
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @PostMapping("/batches/{id}/revalidate")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public ResponseEntity<Void> revalidate(@PathVariable Long id) {
        service.revalidate(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/batches/{id}/review")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_VIEW')")
    public List<Map<String, Object>> review(@PathVariable Long id,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(required = false) String search,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                             @RequestParam(required = false) String region,
                                             @RequestParam(required = false) String location,
                                             @RequestParam(required = false) String deviceId) {
        return service.review(id, status, search, dateFrom, dateTo, region, location, deviceId);
    }

    @GetMapping("/batches/{id}/review-summary")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_VIEW')")
    public Map<String, Object> reviewSummary(@PathVariable Long id) {
        return service.reviewSummary(id);
    }

    @PostMapping("/staged-rows/{rowId}/correction")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public ResponseEntity<Void> addCorrection(@PathVariable Long rowId, @Valid @RequestBody BasRowCorrectionRequest request, Authentication authentication) {
        service.addCorrection(rowId, request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/staged-rows/{rowId}/both-missing-corrections")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public ResponseEntity<Void> addBothMissingCorrections(@PathVariable Long rowId, @Valid @RequestBody BasBothPunchCorrectionRequest request, Authentication authentication) {
        service.addBothMissingPunchCorrections(rowId, request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/staged-rows/{rowId}/disposition")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public ResponseEntity<Void> setDisposition(@PathVariable Long rowId, @Valid @RequestBody BasRowDispositionRequest request, Authentication authentication) {
        service.setDisposition(rowId, request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/staged-rows/bulk-disposition")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public Map<String, Object> bulkDisposition(@Valid @RequestBody BasBulkDispositionRequest request, Authentication authentication) {
        return service.bulkSetDisposition(request, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/staged-rows/bulk-correction")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public Map<String, Object> bulkCorrection(@Valid @RequestBody BasBulkCorrectionRequest request, Authentication authentication) {
        return service.bulkAddMissingPunchCorrections(request, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/batches/{id}/submit")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public Map<String, Object> submit(@PathVariable Long id, @Valid @RequestBody BasBatchSubmitRequest request, Authentication authentication) {
        return service.submit(id, Boolean.TRUE.equals(request.acknowledged()), SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/batches/{id}/cancel")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_PREPARE')")
    public ResponseEntity<Void> cancel(@PathVariable Long id, @RequestBody(required = false) BasBatchCancelRequest request, Authentication authentication) {
        boolean callerMayOverride = rbac.hasPermission(authentication, "BAS_IMPORT_APPROVE");
        service.cancel(id, request == null ? null : request.reason(), SecurityUtils.currentEmployeeId(authentication), callerMayOverride);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/batches/{id}/approve")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_APPROVE')")
    public ResponseEntity<Void> approve(@PathVariable Long id, Authentication authentication) {
        service.approve(id, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/batches/{id}/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_APPROVE')")
    public ResponseEntity<Void> reject(@PathVariable Long id, @Valid @RequestBody BasBatchRejectRequest request, Authentication authentication) {
        service.reject(id, request.reason(), SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/batches/{id}/apply")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_APPROVE')")
    public ResponseEntity<Void> apply(@PathVariable Long id, Authentication authentication) {
        service.apply(id, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/batches/{id}/rollback")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BAS_IMPORT_APPROVE')")
    public ResponseEntity<Void> rollback(@PathVariable Long id, @Valid @RequestBody BasBatchRollbackRequest request, Authentication authentication) {
        service.rollback(id, request.reason(), request.confirmation(), SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }
}
