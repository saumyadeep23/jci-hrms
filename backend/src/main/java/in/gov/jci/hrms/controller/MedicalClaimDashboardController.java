package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimBillSectionDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimDirectorFinanceDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimEmployeeDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimFinanceDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimManagingDirectorDashboardResponse;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.MedicalClaimAuthorityGateService;
import in.gov.jci.hrms.service.MedicalClaimDashboardService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import in.gov.jci.hrms.security.ClaimAuthorization;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * MED-10: role-specific dashboards, separate from the operational screens (MED-3/5/6/7). The
 * Director Finance/Managing Director dashboards are gated the same way as MED-7's decision
 * actions - {@code isAuthenticated()} only, with the SAME identity check (the caller must BE the
 * currently resolved post holder) performed before any data is returned, never a flat permission.
 */
@RestController
@RequestMapping("/api/v1/medical-claims/dashboard")
public class MedicalClaimDashboardController {

    private final ClaimAuthorization claimAuthorization;

    private final MedicalClaimDashboardService dashboardService;
    private final MedicalClaimAuthorityGateService authorityGateService;

    public MedicalClaimDashboardController(MedicalClaimDashboardService dashboardService,
                                            MedicalClaimAuthorityGateService authorityGateService, ClaimAuthorization claimAuthorization) {
        this.claimAuthorization = claimAuthorization;
        this.dashboardService = dashboardService;
        this.authorityGateService = authorityGateService;
    }

    @GetMapping("/employee/{employeeCode}")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public MedicalClaimEmployeeDashboardResponse employee(@PathVariable String employeeCode) {
        return dashboardService.employeeDashboard(employeeCode);
    }

    @GetMapping("/bill-section")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_CLAIM_BILL_SECTION_VIEW + "')")
    public MedicalClaimBillSectionDashboardResponse billSection() {
        return dashboardService.billSectionDashboard(claimAuthorization.medicalScope(SecurityContextHolder.getContext().getAuthentication(), "MEDICAL_CLAIM_BILL_SECTION_VIEW"));
    }

    @GetMapping("/finance")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_CLAIM_FINANCE_VIEW + "')")
    public MedicalClaimFinanceDashboardResponse finance() {
        return dashboardService.financeDashboard(claimAuthorization.medicalScope(SecurityContextHolder.getContext().getAuthentication(), "MEDICAL_CLAIM_FINANCE_VIEW"));
    }

    @GetMapping("/director-finance")
    @PreAuthorize("@claimAuthorization.directorFinanceAllJci(authentication)")
    public MedicalClaimDirectorFinanceDashboardResponse directorFinance(Authentication auth) {
        authorityGateService.requireCurrentDirectorFinance(SecurityUtils.currentEmployeeId(auth));
        return dashboardService.directorFinanceDashboard();
    }

    @GetMapping("/managing-director")
    @PreAuthorize("@claimAuthorization.managingDirectorAllJci(authentication)")
    public MedicalClaimManagingDirectorDashboardResponse managingDirector(Authentication auth) {
        authorityGateService.requireCurrentManagingDirector(SecurityUtils.currentEmployeeId(auth));
        return dashboardService.managingDirectorDashboard();
    }
}
