package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalRateLookupResponse;
import in.gov.jci.hrms.dto.MedicalRateMasterRequest;
import in.gov.jci.hrms.dto.MedicalRateMasterResponse;
import in.gov.jci.hrms.dto.MedicalRateMasterReviewRequest;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.MedicalRateMasterStatus;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.MedicalRateMasterService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
import java.util.List;

/**
 * MED-1: Policy & Rate Master admin workflow (maker-checker) plus the broadly-granted employee
 * eligibility lookup. Admin endpoints (list-by-status/category, history, submit, approve, reject,
 * deactivate) require {@code MEDICAL_RATE_MASTER_*} permissions. {@code /lookup} requires only
 * {@code MEDICAL_RATE_ELIGIBILITY_VIEW} (granted to every employee via role USER) and never
 * exposes maker/checker metadata or non-ACTIVE rows.
 */
@RestController
@RequestMapping("/api/v1/medical/rate-masters")
public class MedicalRateMasterController {

    private final MedicalRateMasterService service;

    public MedicalRateMasterController(MedicalRateMasterService service) {
        this.service = service;
    }

    @GetMapping("/lookup")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_ELIGIBILITY_VIEW + "')")
    public List<MedicalRateLookupResponse> lookup(
            @RequestParam MedicalRateCategory category,
            @RequestParam(required = false) String term, Authentication authentication) {
        return service.lookupForEmployee(category, SecurityUtils.currentEmployeeId(authentication), term);
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_MASTER_VIEW + "')")
    public Page<MedicalRateMasterResponse> list(
            @RequestParam(required = false) MedicalRateMasterStatus status,
            @RequestParam(required = false) MedicalRateCategory category,
            Pageable pageable) {
        if (status != null) {
            return service.listByStatus(status, pageable);
        }
        if (category != null) {
            return service.listByCategory(category, pageable);
        }
        return service.listByStatus(MedicalRateMasterStatus.PENDING_REVIEW, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_MASTER_VIEW + "')")
    public MedicalRateMasterResponse getById(@PathVariable Long id) {
        return service.getById(id);
    }

    @GetMapping("/history")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_MASTER_VIEW + "')")
    public List<MedicalRateMasterResponse> history(
            @RequestParam MedicalRateCategory category, @RequestParam String itemCode) {
        return service.history(category, itemCode);
    }

    @PostMapping
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_MASTER_SUBMIT + "')")
    public ResponseEntity<MedicalRateMasterResponse> submit(
            @Valid @RequestBody MedicalRateMasterRequest request, Authentication authentication) {
        MedicalRateMasterResponse created = service.submit(request, SecurityUtils.currentEmployeeId(authentication));
        return ResponseEntity.created(URI.create("/api/v1/medical/rate-masters/" + created.id())).body(created);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_MASTER_APPROVE + "')")
    public MedicalRateMasterResponse approve(
            @PathVariable Long id, @RequestBody(required = false) MedicalRateMasterReviewRequest request,
            Authentication authentication) {
        String remarks = request != null ? request.remarks() : null;
        return service.approve(id, remarks, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_MASTER_APPROVE + "')")
    public MedicalRateMasterResponse reject(
            @PathVariable Long id, @RequestBody MedicalRateMasterReviewRequest request, Authentication authentication) {
        return service.reject(id, request.remarks(), SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_RATE_MASTER_APPROVE + "')")
    public MedicalRateMasterResponse deactivate(@PathVariable Long id) {
        return service.deactivate(id);
    }
}
