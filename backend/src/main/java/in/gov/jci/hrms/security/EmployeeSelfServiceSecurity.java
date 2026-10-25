package in.gov.jci.hrms.security;

import in.gov.jci.hrms.repository.EmployeeRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Self-service belongs to an authenticated employee, independent of assigned operational roles. */
@Component("employeeSelfService")
public class EmployeeSelfServiceSecurity {
    private final EmployeeRepository employees;

    public EmployeeSelfServiceSecurity(EmployeeRepository employees) {
        this.employees = employees;
    }

    public boolean isEmployee(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) return false;
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        return employeeId != null && employees.existsById(employeeId);
    }
}
