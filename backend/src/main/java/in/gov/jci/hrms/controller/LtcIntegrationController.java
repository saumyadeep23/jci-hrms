package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LtcEmployeeContext;
import in.gov.jci.hrms.dto.LtcHomeTownContext;
import in.gov.jci.hrms.dto.LtcIntegrationContext;
import in.gov.jci.hrms.dto.LtcLeaveValidation;
import in.gov.jci.hrms.dto.LtcTadaEntitlement;
import in.gov.jci.hrms.dto.LtcTravellerCandidate;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.service.LtcIntegrationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * LTC-4 Cross-Module Integration endpoints.
 *
 * <p>All employee-specific paths use Employee Code (e.g. {@code /employee/2801/...}).
 * Internal employee.id is never exposed as a URL parameter.
 *
 * <p>Security model: reads require LTC_ENTITLEMENT_VIEW;
 * sanction-time revalidation requires LTC_SANCTION_CREATE.
 */
@RestController
@RequestMapping("/api/v1/ltc/integration")
public class LtcIntegrationController {

    private final LtcIntegrationService integrationService;

    public LtcIntegrationController(LtcIntegrationService integrationService) {
        this.integrationService = integrationService;
    }

    @GetMapping("/employee/{employeeCode}")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<LtcEmployeeContext> getEmployeeContext(
            @PathVariable String employeeCode, Authentication auth) {
        return ResponseEntity.ok(integrationService.resolveEmployeeContextByCode(employeeCode));
    }

    @GetMapping("/employee/{employeeCode}/travellers")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<List<LtcTravellerCandidate>> getApprovedTravellers(
            @PathVariable String employeeCode, Authentication auth) {
        return ResponseEntity.ok(integrationService.resolveApprovedTravellersByCode(employeeCode));
    }

    @GetMapping("/employee/{employeeCode}/home-town")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<LtcHomeTownContext> getHomeTown(
            @PathVariable String employeeCode, Authentication auth) {
        return ResponseEntity.ok(integrationService.resolveHomeTownByCode(employeeCode));
    }

    @GetMapping("/employee/{employeeCode}/tada-entitlement")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<LtcTadaEntitlement> getTadaEntitlement(
            @PathVariable String employeeCode, Authentication auth) {
        return ResponseEntity.ok(integrationService.resolveEntitlementByCode(employeeCode));
    }

    @GetMapping("/employee/{employeeCode}/leave/{leaveId}/validate")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<LtcLeaveValidation> validateLeave(
            @PathVariable String employeeCode,
            @PathVariable Long leaveId,
            @RequestParam(defaultValue = "false") boolean requireSanctioned,
            Authentication auth) {
        return ResponseEntity.ok(integrationService.validateLeaveByCode(employeeCode, leaveId, requireSanctioned));
    }

    @PostMapping("/employee/{employeeCode}/leave/{leaveId}/revalidate-for-sanction")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_SANCTION_CREATE + "')")
    public ResponseEntity<LtcLeaveValidation> revalidateLeaveForSanction(
            @PathVariable String employeeCode,
            @PathVariable Long leaveId,
            Authentication auth) {
        return ResponseEntity.ok(integrationService.revalidateLeaveForSanctionByCode(employeeCode, leaveId));
    }

    @GetMapping("/employee/{employeeCode}/context")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<LtcIntegrationContext> getFullContext(
            @PathVariable String employeeCode,
            @RequestParam(required = false) Long leaveId,
            Authentication auth) {
        return ResponseEntity.ok(integrationService.resolveFullContextByCode(employeeCode, leaveId));
    }
}
