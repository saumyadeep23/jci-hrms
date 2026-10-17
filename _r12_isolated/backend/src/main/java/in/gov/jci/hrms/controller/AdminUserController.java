package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.AdminUserSummaryResponse;
import in.gov.jci.hrms.dto.EmployeeOnboardingSummaryResponse;
import in.gov.jci.hrms.security.auth.AdminUserQueryService;
import in.gov.jci.hrms.security.auth.EmployeeOnboardingDirectoryService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** RBAC_SECURITY_REQUIREMENTS.md - USER_VIEW (SYSTEM_ADMIN/HR_ADMIN in the V94 seed). Read-only; provisioning/invite/role-assign stay on AdminOnboardingController/AdminUserRoleController. */
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AdminUserQueryService queryService;
    private final EmployeeOnboardingDirectoryService onboardingDirectoryService;

    public AdminUserController(AdminUserQueryService queryService, EmployeeOnboardingDirectoryService onboardingDirectoryService) {
        this.queryService = queryService;
        this.onboardingDirectoryService = onboardingDirectoryService;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_VIEW')")
    public List<AdminUserSummaryResponse> list() {
        return queryService.listAll();
    }

    @GetMapping("/onboarding-directory")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_VIEW')")
    public List<EmployeeOnboardingSummaryResponse> onboardingDirectory() {
        return onboardingDirectoryService.list();
    }
}
