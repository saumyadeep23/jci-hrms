package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BaselineTakeOnRequest;
import in.gov.jci.hrms.dto.BaselineTakeOnResponse;
import in.gov.jci.hrms.service.LeaveBaselineTakeOnService;
import in.gov.jci.hrms.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import java.util.List;
import java.util.UUID;
import in.gov.jci.hrms.dto.UnifiedElReconciliationPreview;
import in.gov.jci.hrms.service.UnifiedElReconciliationService;

/**
 * PIMS ALMS Phase 2, Section 1. "HR_SUPER_ADMIN" (as named in the spec) does
 * not exist as a role anywhere in this codebase - roles are opaque JWT
 * strings, and the established convention for this class of admin-only
 * leave/attendance endpoint is hasRole('HR_ADMIN')
 * (see e.g. RegionalOfficeController, DpcController), reused here.
 */
@RestController
@RequestMapping("/api/v1/admin/leave/baseline-takeon")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_PERS', 'HR_MAKER_PERS')")
public class LeaveBaselineTakeOnController {

    private final LeaveBaselineTakeOnService baselineTakeOnService;
    private final UnifiedElReconciliationService unifiedElReconciliationService;

    public LeaveBaselineTakeOnController(LeaveBaselineTakeOnService baselineTakeOnService, UnifiedElReconciliationService unifiedElReconciliationService) {
        this.baselineTakeOnService = baselineTakeOnService;
        this.unifiedElReconciliationService = unifiedElReconciliationService;
    }

    @PostMapping
    public ResponseEntity<BaselineTakeOnResponse> takeOn(@Valid @RequestBody BaselineTakeOnRequest request, Authentication authentication) {
        boolean hasPersonnelAdminAuthority = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_HR_ADMIN".equals(a.getAuthority()) || "ROLE_HR_ADMIN_PERS".equals(a.getAuthority()));
        boolean maker = !hasPersonnelAdminAuthority && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_HR_MAKER_PERS".equals(a.getAuthority()));
        return ResponseEntity.status(HttpStatus.CREATED).body(
                baselineTakeOnService.takeOn(request, SecurityUtils.currentUsername(authentication), maker));
    }

    @PostMapping("/{baselineId}/approve")
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_PERS')")
    public BaselineTakeOnResponse approve(@PathVariable UUID baselineId, Authentication authentication) {
        return baselineTakeOnService.approve(baselineId, SecurityUtils.currentUsername(authentication));
    }

    @GetMapping
    public List<BaselineTakeOnResponse> history() {
        return baselineTakeOnService.history();
    }

    @PostMapping("/{baselineId}/unified-el-reconciliation/preview")
    public UnifiedElReconciliationPreview previewUnifiedElReconciliation(@PathVariable UUID baselineId) {
        return unifiedElReconciliationService.preview(baselineId);
    }

    @PostMapping("/{baselineId}/unified-el-reconciliation/apply")
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_PERS')")
    public UnifiedElReconciliationPreview applyUnifiedElReconciliation(@PathVariable UUID baselineId) {
        return unifiedElReconciliationService.apply(baselineId);
    }
}
