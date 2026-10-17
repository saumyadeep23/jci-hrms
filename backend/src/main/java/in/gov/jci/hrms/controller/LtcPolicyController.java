package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LtcChangeRequestDto;
import in.gov.jci.hrms.dto.LtcChangeRequestResponse;
import in.gov.jci.hrms.dto.LtcEligibilityResult;
import in.gov.jci.hrms.dto.LtcPolicyAuthorityResponse;
import in.gov.jci.hrms.dto.LtcPolicyRuleResponse;
import in.gov.jci.hrms.entity.LtcChangeRequestStatus;
import in.gov.jci.hrms.entity.LtcRuleStatus;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.LtcEligibilityService;
import in.gov.jci.hrms.service.LtcPolicyAdminService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * LTC-1 Policy & Eligibility Engine endpoints.
 *
 * <p>Security model:
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS): LTC_POLICY_SUBMIT, LTC_POLICY_VIEW, LTC_ELIGIBILITY_VIEW</li>
 *   <li>Checker (HR_ADMIN): LTC_POLICY_APPROVE, LTC_POLICY_VIEW, LTC_ELIGIBILITY_VIEW</li>
 *   <li>Read-only (AUDITOR, DIRECTOR, CMD): LTC_POLICY_VIEW, LTC_ELIGIBILITY_VIEW</li>
 * </ul>
 *
 * <p>This is POLICY/ELIGIBILITY ADMINISTRATION only.
 * No employee application form, no block ledger, no TA/DA, no reimbursement.
 */
@RestController
@RequestMapping("/api/v1/ltc/policy")
public class LtcPolicyController {

    private final LtcPolicyAdminService adminService;
    private final LtcEligibilityService eligibilityService;
    private final RbacSecurity rbac;

    public LtcPolicyController(LtcPolicyAdminService adminService,
                                LtcEligibilityService eligibilityService,
                                RbacSecurity rbac) {
        this.adminService = adminService;
        this.eligibilityService = eligibilityService;
        this.rbac = rbac;
    }

    // ---------------------------------------------------------------- Authorities

    @GetMapping("/authorities")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public Page<LtcPolicyAuthorityResponse> listAuthorities(Pageable pageable) {
        return adminService.listAuthorities(pageable);
    }

    @GetMapping("/authorities/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public LtcPolicyAuthorityResponse getAuthority(@PathVariable Long id) {
        return adminService.getAuthority(id);
    }

    @GetMapping("/authorities/effective")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public List<LtcPolicyAuthorityResponse> getEffectiveAuthorities(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return adminService.listEffectiveAuthorities(asOf != null ? asOf : LocalDate.now());
    }

    // ---------------------------------------------------------------- Rules

    @GetMapping("/rules")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public Page<LtcPolicyRuleResponse> listRules(
            @RequestParam(required = false) LtcRuleStatus status,
            Pageable pageable) {
        return adminService.listRules(status, pageable);
    }

    @GetMapping("/rules/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public LtcPolicyRuleResponse getRule(@PathVariable Long id) {
        return adminService.getRule(id);
    }

    @GetMapping("/rules/history/{ruleCode}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public List<LtcPolicyRuleResponse> getRuleHistory(@PathVariable String ruleCode) {
        return adminService.getRuleHistory(ruleCode);
    }

    @GetMapping("/rules/effective")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public List<LtcPolicyRuleResponse> getEffectiveRules(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return adminService.getEffectiveRules(asOf != null ? asOf : LocalDate.now());
    }

    // ---------------------------------------------------------------- Change requests

    @PostMapping("/change-requests")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_SUBMIT')")
    public ResponseEntity<LtcChangeRequestResponse> submitChangeRequest(
            @Valid @RequestBody LtcChangeRequestDto dto, Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        LtcChangeRequestResponse response = adminService.submitRequest(dto, userId);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/change-requests/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_APPROVE')")
    public LtcChangeRequestResponse approveRequest(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        return adminService.approveRequest(id, userId, body.getOrDefault("remarks", ""));
    }

    @PostMapping("/change-requests/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_APPROVE')")
    public LtcChangeRequestResponse rejectRequest(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        return adminService.rejectRequest(id, userId, body.getOrDefault("remarks", ""));
    }

    @GetMapping("/change-requests")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public Page<LtcChangeRequestResponse> listRequests(
            @RequestParam(required = false) LtcChangeRequestStatus status,
            Pageable pageable) {
        return adminService.listRequests(status, pageable);
    }

    @GetMapping("/change-requests/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public LtcChangeRequestResponse getRequest(@PathVariable Long id) {
        return adminService.getRequest(id);
    }

    // ---------------------------------------------------------------- Eligibility

    @GetMapping("/eligibility/{employeeId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_ELIGIBILITY_VIEW')")
    public LtcEligibilityResult evaluateEligibility(
            @PathVariable Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        LocalDate evaluationDate = asOf != null ? asOf : LocalDate.now(LtcEligibilityService.IST);
        return eligibilityService.evaluate(employeeId, evaluationDate, userId);
    }
}
