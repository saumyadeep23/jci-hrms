package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TdsDeclarationComplianceResponse;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.TdsDeclarationComplianceService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** TDS Workspace's "Employee Declarations" tab - HR/Finance read-only compliance view, scoped to the caller's grant. */
@RestController
@RequestMapping("/api/v1/tds-workspace/declarations")
public class TdsDeclarationComplianceController {

    private final TdsDeclarationComplianceService service;
    private final RbacSecurity rbacSecurity;

    public TdsDeclarationComplianceController(TdsDeclarationComplianceService service, RbacSecurity rbacSecurity) {
        this.service = service;
        this.rbacSecurity = rbacSecurity;
    }

    @GetMapping("/compliance")
    @PreAuthorize("@rbac.hasPermission(authentication, 'TDS_DECLARATION_COMPLIANCE_VIEW')")
    public TdsDeclarationComplianceResponse compliance(@RequestParam String financialYear, Authentication authentication) {
        return service.complianceSummary(financialYear, rbacSecurity.resolveScopedAccess(authentication, "TDS_DECLARATION_COMPLIANCE_VIEW"));
    }
}
