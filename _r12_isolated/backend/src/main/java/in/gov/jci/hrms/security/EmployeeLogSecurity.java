package in.gov.jci.hrms.security;

import in.gov.jci.hrms.service.SupervisorResolutionService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Backend BOLA guard for the Employee Log, independent of frontend role names. */
@Component("employeeLogSec")
public class EmployeeLogSecurity {
    private final SupervisorResolutionService supervisors;
    private final RbacSecurity rbac;

    public EmployeeLogSecurity(SupervisorResolutionService supervisors, RbacSecurity rbac) {
        this.supervisors = supervisors;
        this.rbac = rbac;
    }

    public boolean canView(Authentication authentication, Long targetEmployeeId) {
        Long caller = SecurityUtils.currentEmployeeId(authentication);
        if (caller == null || targetEmployeeId == null) return false;
        if (caller.equals(targetEmployeeId)) return true;
        boolean reportingAuthority = supervisors.resolveSupervisor(targetEmployeeId)
                .map(value -> caller.equals(value.employee().getId())).orElse(false);
        return reportingAuthority || rbac.hasPermissionInScope(authentication,
                RbacPermission.EMPLOYEE_LOG_VIEW, targetEmployeeId);
    }
}
