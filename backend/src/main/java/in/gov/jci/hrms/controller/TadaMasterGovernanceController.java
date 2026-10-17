package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeTadaEntitlementResponse;
import in.gov.jci.hrms.dto.TadaChangeRequestRequest;
import in.gov.jci.hrms.dto.TadaChangeRequestResponse;
import in.gov.jci.hrms.dto.TadaDecisionRequest;
import in.gov.jci.hrms.dto.TadaJourneyEntitlementResponse;
import in.gov.jci.hrms.dto.TadaPolicySummaryResponse;
import in.gov.jci.hrms.dto.TadaPolicyRuleCatalogResponse;
import in.gov.jci.hrms.entity.TadaMasterChangeStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TadaMasterGovernanceService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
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
 * TA/DA Policy & Entitlement console - HR_ADMIN/HR_ADMIN_BILL only (per requirement, Finance
 * roles get no edit rights here regardless of their disbursement access). View endpoints and the
 * maker/checker/publisher actions are split into separate permissions (TADA_MASTER_VIEW/SUBMIT/
 * VERIFY/PUBLISH) but both roles hold all four (V207) - matching the DaRateHistoryController/
 * HolidayController master-data mutation @PreAuthorize pattern used elsewhere in this codebase.
 *
 * <p>tada_rate_master-backed endpoints (/rates, /rates/history) were removed here (2026-10 TA/DA
 * policy & entitlement rectification) - that table is blank and was never an authoritative
 * policy source. The authoritative rule rows (DA duration, local tour, outstation, road, journey)
 * are all surfaced read-only via {@code /policies/{policyId}/rules}; journey entitlement is
 * additionally editable through the existing change-request endpoints below.
 */
@RestController
@RequestMapping("/api/v1/tada-master")
public class TadaMasterGovernanceController {

    private static final String VIEW = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL') or @rbac.hasPermission(authentication, 'TADA_MASTER_VIEW')";
    private static final String SUBMIT = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL') or @rbac.hasPermission(authentication, 'TADA_MASTER_SUBMIT')";
    private static final String VERIFY = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL') or @rbac.hasPermission(authentication, 'TADA_MASTER_VERIFY')";
    private static final String PUBLISH = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL') or @rbac.hasPermission(authentication, 'TADA_MASTER_PUBLISH')";

    private final TadaMasterGovernanceService service;

    public TadaMasterGovernanceController(TadaMasterGovernanceService service) {
        this.service = service;
    }

    @GetMapping("/policies")
    @PreAuthorize(VIEW)
    public List<TadaPolicySummaryResponse> listPolicies() {
        return service.listPolicies();
    }

    @GetMapping("/policies/{policyId}/journey-entitlements")
    @PreAuthorize(VIEW)
    public List<TadaJourneyEntitlementResponse> journeyEntitlements(@PathVariable Long policyId) {
        return service.listJourneyEntitlements(policyId);
    }

    @GetMapping("/policies/{policyId}/rules")
    @PreAuthorize(VIEW)
    public TadaPolicyRuleCatalogResponse policyRules(@PathVariable Long policyId) { return service.policyRuleCatalog(policyId); }

    @GetMapping("/employees/{employeeId}/preview")
    @PreAuthorize(VIEW)
    public EmployeeTadaEntitlementResponse previewEmployee(@PathVariable Long employeeId) {
        return service.previewForEmployee(employeeId);
    }

    @GetMapping("/requests")
    @PreAuthorize(VIEW)
    public Page<TadaChangeRequestResponse> listRequests(@RequestParam(required = false) TadaMasterChangeStatus status, Pageable pageable) {
        return service.listRequests(status, pageable);
    }

    @GetMapping("/requests/{id}")
    @PreAuthorize(VIEW)
    public TadaChangeRequestResponse getRequest(@PathVariable Long id) {
        return service.getRequest(id);
    }

    @PostMapping("/requests")
    @PreAuthorize(SUBMIT)
    public ResponseEntity<TadaChangeRequestResponse> createDraft(@Valid @RequestBody TadaChangeRequestRequest request, Authentication authentication) {
        TadaChangeRequestResponse created = service.createDraft(request, requireActorId(authentication));
        return ResponseEntity.created(URI.create("/api/v1/tada-master/requests/" + created.id())).body(created);
    }

    @PostMapping("/requests/{id}/submit")
    @PreAuthorize(SUBMIT)
    public TadaChangeRequestResponse submit(@PathVariable Long id, Authentication authentication) {
        return service.submit(id, requireActorId(authentication));
    }

    @PostMapping("/requests/{id}/verify")
    @PreAuthorize(VERIFY)
    public TadaChangeRequestResponse verify(@PathVariable Long id, @RequestBody(required = false) TadaDecisionRequest body, Authentication authentication) {
        return service.verify(id, requireActorId(authentication), body != null ? body.remarks() : null);
    }

    @PostMapping("/requests/{id}/publish")
    @PreAuthorize(PUBLISH)
    public TadaChangeRequestResponse publish(@PathVariable Long id, @RequestBody(required = false) TadaDecisionRequest body, Authentication authentication) {
        return service.publish(id, requireActorId(authentication), body != null ? body.remarks() : null);
    }

    @PostMapping("/requests/{id}/reject")
    @PreAuthorize(PUBLISH)
    public TadaChangeRequestResponse reject(@PathVariable Long id, @RequestBody(required = false) TadaDecisionRequest body, Authentication authentication) {
        return service.reject(id, requireActorId(authentication), body != null ? body.remarks() : null);
    }

    private Long requireActorId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Your token has no employee_id claim - cannot attribute this TA/DA governance action");
        }
        return employeeId;
    }
}
