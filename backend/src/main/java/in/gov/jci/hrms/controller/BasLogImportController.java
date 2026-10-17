package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BasImportAcceptedResult;
import in.gov.jci.hrms.dto.BasManualPunchRequest;
import in.gov.jci.hrms.dto.BasPendingResolutionRequest;
import in.gov.jci.hrms.dto.BasReimportPreparationRequest;
import in.gov.jci.hrms.dto.BasReimportPreparationResult;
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

/** Admin-only physical biometric attendance-system import, its background job progress, and pending-date resolution. */
@RestController
@RequestMapping("/api/attendance/bas-log-import")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SYSTEM_ADMIN')")
public class BasLogImportController {
    private final BasLogImportService service;
    public BasLogImportController(BasLogImportService service) { this.service = service; }

    /** Returns immediately with a batch id once the workbook has been READ; matching/importing runs as a background job - poll {@code /batches/{id}/progress}. */
    @PostMapping(value = "/upload", consumes = "multipart/form-data")
    public BasImportAcceptedResult upload(@RequestPart("file") MultipartFile file, Authentication authentication) {
        return service.acceptUpload(file, SecurityUtils.currentEmployeeId(authentication));
    }

    @GetMapping("/batches/{id}/progress")
    public Map<String, Object> progress(@PathVariable Long id) {
        return service.progress(id);
    }

    @PostMapping("/manual-punch")
    public ResponseEntity<Void> manualPunch(@Valid @RequestBody BasManualPunchRequest request, Authentication authentication) {
        service.addManualPunch(request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/prepare-reimport")
    public BasReimportPreparationResult prepareReimport(@Valid @RequestBody BasReimportPreparationRequest request, Authentication authentication) {
        return service.prepareForReimport(request, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/pending/{rowId}/resolve")
    public ResponseEntity<Void> resolve(@PathVariable Long rowId, @Valid @RequestBody BasPendingResolutionRequest request, Authentication authentication) {
        service.resolvePending(rowId, request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/batches")
    public List<Map<String, Object>> batches() { return service.batches(); }

    /** status defaults to PENDING_CLASSIFICATION (the pending-date queue); pass SKIPPED/IMPORTED/RESOLVED/ALL with a batchId for a batch's own row-level history. */
    @GetMapping("/rows")
    public List<Map<String, Object>> rows(@RequestParam(required = false) Long batchId,
                                           @RequestParam(required = false, defaultValue = "PENDING_CLASSIFICATION") String status,
                                           @RequestParam(required = false) String search,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                           @RequestParam(required = false) String resolutionType) {
        return service.rows(batchId, status, search, dateFrom, dateTo, resolutionType);
    }
}
