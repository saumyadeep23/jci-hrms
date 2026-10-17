package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.function.Function;

@Component("leaveSec")
public class LeaveApplicationSecurity {

    private final LeaveApplicationRepository leaveApplicationRepository;

    public LeaveApplicationSecurity(LeaveApplicationRepository leaveApplicationRepository) {
        this.leaveApplicationRepository = leaveApplicationRepository;
    }

    private RbacSecurity rbac;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRbac(RbacSecurity value) { this.rbac = value; }

    /** RBAC permission held over the applicant's OFFICE / REGION / HO / ALL_JCI scope (never a blanket role): the business-scope check for HR actions on another employee's application. */
    public boolean hasPermissionForApplication(Authentication authentication, Long leaveApplicationId, String permissionCode) {
        if (rbac == null) return false;
        return leaveApplicationRepository.findById(leaveApplicationId)
                .map(a -> rbac.hasPermissionInScope(authentication, permissionCode, a.getEmployee().getId()))
                .orElse(false);
    }

    public boolean isSelf(Authentication authentication, Long leaveApplicationId) {
        return matches(authentication, leaveApplicationId, LeaveApplication::getEmployee);
    }

    /** approverEmployee is the supervisor SupervisorResolutionService resolved when the application was submitted. */
    public boolean isApprover(Authentication authentication, Long leaveApplicationId) {
        return matches(authentication, leaveApplicationId, LeaveApplication::getApproverEmployee);
    }

    /** currentAssignedTo moves with every forward() - the multi-tier routing counterpart of isApprover() above, which never changes after submit(). */
    public boolean isCurrentAssignee(Authentication authentication, Long leaveApplicationId) {
        return matches(authentication, leaveApplicationId, LeaveApplication::getCurrentAssignedTo);
    }

    private boolean matches(Authentication authentication, Long leaveApplicationId,
                             Function<LeaveApplication, Employee> role) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null) {
            return false;
        }
        return leaveApplicationRepository.findById(leaveApplicationId)
                .map(role)
                .map(Employee::getId)
                .map(callerEmployeeId::equals)
                .orElse(false);
    }
}
