package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeTadaEntitlementResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TadaEntitlementResolutionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Employee self-service "My TA/DA Entitlement" - read-only, own-record-only. Ownership is
 * resolved here from the caller's own JWT (never a client-supplied employeeId), mirroring
 * EssNpsDeclarationController. Resolved exclusively from the five authoritative policy tables
 * (never tada_rate_master, which is blank and not an authoritative policy source) - only the
 * slice that applies to the caller's own Pay Scale/posting office, not the full master tables.
 */
@RestController
@RequestMapping("/api/v1/self-service/tada-entitlement")
@PreAuthorize("isAuthenticated()")
public class EssTadaEntitlementController {

    private final TadaEntitlementResolutionService resolutionService;

    public EssTadaEntitlementController(TadaEntitlementResolutionService resolutionService) {
        this.resolutionService = resolutionService;
    }

    @GetMapping("/mine")
    public EmployeeTadaEntitlementResponse mine(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Your token has no employee_id claim - cannot resolve whose TA/DA entitlement this is");
        }
        return resolutionService.resolveForEmployee(employeeId);
    }
}
