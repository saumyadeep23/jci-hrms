package in.gov.jci.hrms.service;

import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.springframework.stereotype.Service;

/** Resolves attribution from persisted assignments, never JWT role claims. */
@Service
public class RpAuditContextService {
 private final EmployeeRepository employees; private final UserRoleAssignmentRepository assignments;
 public RpAuditContextService(EmployeeRepository employees,UserRoleAssignmentRepository assignments){this.employees=employees;this.assignments=assignments;}
 public String roleFor(String employeeCode,String permission){return employees.findByEmployeeCode(employeeCode).map(e->assignments.findActiveAssignmentsGrantingPermissionAtOrgScope(e.getId(),permission).stream().map(a->a.getRoleCode()).sorted().findFirst().orElse("SYSTEM")).orElse("SYSTEM");}
}
