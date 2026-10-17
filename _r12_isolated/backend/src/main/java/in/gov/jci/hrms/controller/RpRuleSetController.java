package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.RpApprovalDto;
import in.gov.jci.hrms.dto.RpPromotionPathPreviewResponse;
import in.gov.jci.hrms.dto.RpRuleSetRequestDto;
import in.gov.jci.hrms.dto.RpRuleSetRequestResponse;
import in.gov.jci.hrms.dto.RpRuleSetResponse;
import in.gov.jci.hrms.entity.RpRuleSetRequestStatus;
import in.gov.jci.hrms.entity.RpRuleSetRequestType;
import in.gov.jci.hrms.entity.RpRuleSetStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.RpRuleSetService;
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
import java.time.LocalDate;

/**
 * Post Management R6: R&P Rules Foundation endpoints.
 *
 * <p>Security model (organisation-wide scope, consistent with POST-04/POST-08):
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS): POST_RP_SUBMIT, POST_RP_VIEW</li>
 *   <li>Checker (HR_ADMIN): POST_RP_APPROVE, POST_RP_VIEW</li>
 *   <li>Read-only (AUDITOR, DIRECTOR, CMD): POST_RP_VIEW</li>
 * </ul>
 *
 * <p><b>This is configuration only.</b>  No promotion transaction, incumbency, payroll,
 * leave, attendance, or APAR row is created or modified by any endpoint here.
 */
@RestController
@RequestMapping("/api/v1/post-management/rp-rules")
public class RpRuleSetController {

    private final RpRuleSetService service;

    public RpRuleSetController(RpRuleSetService service) {
        this.service = service;
    }

    // ---------------------------------------------------------------- Approved rule sets (read)

    @GetMapping("/rule-sets")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public Page<RpRuleSetResponse> listRuleSets(
            @RequestParam(required = false) RpRuleSetStatus status,
            Pageable pageable) {
        return service.searchRuleSets(status, pageable);
    }

    @GetMapping("/rule-sets/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public RpRuleSetResponse getRuleSet(@PathVariable Long id) {
        return service.getRuleSetById(id);
    }

    // ---------------------------------------------------------------- Requests (read)

    @GetMapping("/requests")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public Page<RpRuleSetRequestResponse> listRequests(
            @RequestParam(required = false) RpRuleSetRequestStatus status,
            @RequestParam(required = false) RpRuleSetRequestType requestType,
            @RequestParam(required = false) String submittedBy,
            Pageable pageable) {
        return service.searchRequests(status, requestType, submittedBy, pageable);
    }

    @GetMapping("/requests/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public RpRuleSetRequestResponse getRequest(@PathVariable Long id) {
        return service.getRequestById(id);
    }

    // ---------------------------------------------------------------- Maker: submit

    @PostMapping("/requests")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_SUBMIT')")
    public ResponseEntity<RpRuleSetRequestResponse> submit(
            @Valid @RequestBody RpRuleSetRequestDto dto,
            Authentication authentication) {
        String username = SecurityUtils.currentUsername(authentication);
        RpRuleSetRequestResponse created = service.submit(dto, username);
        return ResponseEntity
                .created(URI.create("/api/v1/post-management/rp-rules/requests/" + created.id()))
                .body(created);
    }

    // ---------------------------------------------------------------- Checker: approve / reject / return

    @PostMapping("/requests/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_APPROVE')")
    public RpRuleSetRequestResponse approve(
            @PathVariable Long id,
            @RequestBody RpApprovalDto dto,
            Authentication authentication) {
        return service.approve(id, dto.expectedVersion(), dto.remarks(),
                SecurityUtils.currentUsername(authentication));
    }

    @PostMapping("/requests/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_APPROVE')")
    public RpRuleSetRequestResponse reject(
            @PathVariable Long id,
            @RequestBody RpApprovalDto dto,
            Authentication authentication) {
        return service.reject(id, dto.expectedVersion(), dto.remarks(),
                SecurityUtils.currentUsername(authentication));
    }

    @PostMapping("/requests/{id}/return")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_APPROVE')")
    public RpRuleSetRequestResponse returnToMaker(
            @PathVariable Long id,
            @RequestBody RpApprovalDto dto,
            Authentication authentication) {
        return service.returnToMaker(id, dto.expectedVersion(), dto.remarks(),
                SecurityUtils.currentUsername(authentication));
    }

    // ---------------------------------------------------------------- Maker: resubmit / withdraw

    @PostMapping("/requests/{id}/resubmit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_SUBMIT')")
    public RpRuleSetRequestResponse resubmit(
            @PathVariable Long id,
            Authentication authentication) {
        return service.resubmit(id, SecurityUtils.currentUsername(authentication));
    }

    @PostMapping("/requests/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_SUBMIT')")
    public RpRuleSetRequestResponse withdraw(
            @PathVariable Long id,
            Authentication authentication) {
        return service.withdraw(id, SecurityUtils.currentUsername(authentication));
    }

    // ---------------------------------------------------------------- Preview (read-only)

    /**
     * Read-only promotion-path preview.  Reports whether an effective approved rule exists,
     * whether the target grade is permitted, and target group capacity.
     * Does NOT create a promotion transaction or mark any employee eligible.
     */
    @GetMapping("/preview")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public RpPromotionPathPreviewResponse preview(
            @RequestParam Long feederGroupId,
            @RequestParam Long targetGroupId,
            @RequestParam(required = false) Long feederScaleId,
            @RequestParam(required = false) Long targetScaleId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long roId,
            @RequestParam(required = false) Long dpcId,
            @RequestParam(required = false) LocalDate asOf) {
        return service.preview(feederGroupId, targetGroupId, feederScaleId, targetScaleId,
                departmentId, roId, dpcId, asOf);
    }
}
