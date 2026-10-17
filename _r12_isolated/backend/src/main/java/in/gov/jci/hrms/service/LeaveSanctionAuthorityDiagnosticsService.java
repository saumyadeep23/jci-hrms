package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveSanctionRouteDiagnosticsResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.exception.LeaveRouteConfigurationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Runs an explicit, read-only validation over active employees the caller is already entitled to preview. */
@Service
@Transactional(readOnly = true)
public class LeaveSanctionAuthorityDiagnosticsService {
    private static final String PERMISSION = "LEAVE_AUTHORITY_RULE_VIEW";

    private final EmployeeRepository employees;
    private final LeaveSanctionAuthorityResolver resolver;
    private final RbacSecurity rbac;

    public LeaveSanctionAuthorityDiagnosticsService(EmployeeRepository employees, LeaveSanctionAuthorityResolver resolver,
                                                     RbacSecurity rbac) {
        this.employees = employees;
        this.resolver = resolver;
        this.rbac = rbac;
    }

    public LeaveSanctionRouteDiagnosticsResponse validateActiveEmployees(Authentication authentication, LocalDate date) {
        List<LeaveSanctionRouteDiagnosticsResponse.ResolvedRoute> resolved = new ArrayList<>();
        List<LeaveSanctionRouteDiagnosticsResponse.UnresolvedRoute> unresolved = new ArrayList<>();

        for (Employee employee : employees.findByStatus(EmployeeStatus.ACTIVE)) {
            if (!rbac.hasPermissionInScope(authentication, PERMISSION, employee.getId())) {
                continue;
            }
            try {
                var route = resolver.preview(employee.getId(), date);
                resolved.add(new LeaveSanctionRouteDiagnosticsResponse.ResolvedRoute(
                        employee.getEmployeeCode(), employee.getFullName(), route.designation(), route.posting(),
                        route.department(), route.ruleCode(), route.finalAuthorityName(), route.route().size()));
            } catch (LeaveRouteConfigurationException ex) {
                unresolved.add(new LeaveSanctionRouteDiagnosticsResponse.UnresolvedRoute(
                        employee.getEmployeeCode(), employee.getFullName(), displayDesignation(employee), displayPosting(employee),
                        displayDepartment(employee), ex.getReasonCode(), ex.getDiagnosticMessage(), ex.getConfigurationArea()));
            }
        }

        Comparator<String> employeeCodeOrder = Comparator.nullsLast(String::compareTo);
        resolved.sort(Comparator.comparing(LeaveSanctionRouteDiagnosticsResponse.ResolvedRoute::employeeCode, employeeCodeOrder));
        unresolved.sort(Comparator.comparing(LeaveSanctionRouteDiagnosticsResponse.UnresolvedRoute::employeeCode, employeeCodeOrder));
        return new LeaveSanctionRouteDiagnosticsResponse(resolved.size() + unresolved.size(), resolved.size(), unresolved.size(),
                List.copyOf(resolved), List.copyOf(unresolved));
    }

    private static String displayDesignation(Employee employee) {
        return employee.getDesignation() == null ? "Not configured" : employee.getDesignation().getTitle();
    }
    private static String displayDepartment(Employee employee) {
        return employee.getDepartment() == null ? "Not configured" : employee.getDepartment().getName();
    }
    private static String displayPosting(Employee employee) {
        return employee.getRegionalOffice() == null ? "Not configured" : employee.getRegionalOffice().getName();
    }
}
