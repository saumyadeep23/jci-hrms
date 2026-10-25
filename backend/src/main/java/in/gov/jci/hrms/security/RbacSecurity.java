package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.OfficeType;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Centralized DB-backed permission/scope evaluator (RBAC_SECURITY_REQUIREMENTS.md "centralized
 * scope evaluation" requirement) - generalizes this codebase's existing isSelf pattern
 * (EmployeeSecurity, AttendanceAggregationSecurity, etc., all still in place and unchanged) from
 * "same employee or a hardcoded admin role" to "does this employee's DB-backed role/permission
 * grant reach this target, in this scope."
 *
 * <p>Deliberately independent of JWT role claims (JwtRoleConverter): per
 * RBAC_SECURITY_REQUIREMENTS.md's "OIDC claim trust" requirement, HRMS authorization must come
 * from the application's own role/permission model, not be inferrable from arbitrary IdP token
 * claims. Every check here resolves the caller's identity only as far as their JWT `employee_id`
 * claim (SecurityUtils.currentEmployeeId) and then looks up DB-backed roles/scopes from there -
 * an attacker who could forge role claims (see SEC-001) still could not forge a
 * user_role_assignments row.
 *
 * <p>Scope resolution: SELF and ALL_JCI are fully general. OFFICE compares the target employee's
 * Employee.regionalOffice.id against the assignment's scope_value. HO grants access to any
 * employee whose own regionalOffice.officeType = HEAD_OFFICE (RegionalOffice is the only
 * org-unit tier in this schema - see ScopeType javadoc). REGION has no backing organizational
 * entity in the current schema (no separate "Region" grouping of RegionalOffices exists -
 * confirmed by inspecting Employee/RegionalOffice/OfficeType before implementing this class) and
 * therefore always denies rather than silently granting broader access; a REGION-scoped
 * assignment is data-model-valid (so it can be created once real region data exists) but
 * operationally inert today. This is documented in docs/security/RBAC_MIGRATION_REPORT.md as
 * REQUIRES_BUSINESS_CONFIRMATION.
 */
@Component("rbac")
public class RbacSecurity {

    private static final Set<String> HR_DIRECTORY_ROLES = Set.of(
            ApplicationRole.HR_ADMIN, ApplicationRole.HR_ADMIN_PERS, ApplicationRole.HR_MAKER_PERS,
            ApplicationRole.HR_ADMIN_BILL, ApplicationRole.HR_MAKER_BILL,
            ApplicationRole.HR_ADMIN_EST, ApplicationRole.HR_MAKER_EST);
    private static final Set<String> EMPLOYEE_RECORD_EDIT_ROLES = Set.of(
            ApplicationRole.HR_ADMIN, ApplicationRole.HR_ADMIN_PERS);

    private final UserRoleAssignmentRepository assignmentRepository;
    private final EmployeeRepository employeeRepository;
    private final ApplicationUserRepository userRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;

    public RbacSecurity(UserRoleAssignmentRepository assignmentRepository, EmployeeRepository employeeRepository,
                         ApplicationUserRepository userRepository, RegionalOfficeRepository regionalOfficeRepository) {
        this.assignmentRepository = assignmentRepository;
        this.employeeRepository = employeeRepository;
        this.userRepository = userRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
    }

    /**
     * Phase D (RBAC_SECURITY_REQUIREMENTS.md "authenticated user resolution"): the one place that
     * maps a JWT -> ApplicationUser id. Controllers needing to attribute an action (initiatedBy,
     * assignedBy, etc.) call this rather than re-deriving it themselves. Returns null if the
     * caller's employee has no ApplicationUser row yet (not yet onboarded).
     */
    public Long resolveCurrentUserId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return null;
        }
        return userRepository.findByEmployee_Id(employeeId).map(ApplicationUser::getId).orElse(null);
    }

    /** Does the caller hold ANY active role granting this permission, regardless of scope? */
    public boolean hasPermission(Authentication authentication, String permissionCode) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return false;
        }
        return !assignmentRepository.findActiveAssignmentsGrantingPermission(employeeId, permissionCode).isEmpty();
    }

    /** Every operational HR role may search and view the employee directory. */
    public boolean hasHrDirectoryRole(Authentication authentication) {
        return activeRoleCodes(authentication).stream().anyMatch(HR_DIRECTORY_ROLES::contains);
    }

    /** Only HR Admin and HR Admin Personnel may alter another employee's core record. */
    public boolean mayEditAnotherEmployeeRecord(Authentication authentication, Long targetEmployeeId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        return callerEmployeeId != null && targetEmployeeId != null && !callerEmployeeId.equals(targetEmployeeId)
                && activeRoleCodes(authentication).stream().anyMatch(EMPLOYEE_RECORD_EDIT_ROLES::contains);
    }

    /**
     * VAPT remediation (RVAPT-H2/SEC-027): deliberately narrower than {@link #hasHrDirectoryRole} -
     * PAN/bank-account-number unmasking is limited to the employee themselves or the same two
     * roles trusted to edit another employee's core record (EMPLOYEE_RECORD_EDIT_ROLES); the
     * other HR-directory roles (bill/estate HR makers/admins) have no legitimate need to see an
     * unmasked PAN or bank account number just because they can search the employee directory.
     * Unlike mayEditAnotherEmployeeRecord, this is true for self too - viewing your own PII is
     * never masked.
     */
    public boolean mayViewUnmaskedEmployeePii(Authentication authentication, Long targetEmployeeId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null || targetEmployeeId == null) {
            return false;
        }
        if (callerEmployeeId.equals(targetEmployeeId)) {
            return true;
        }
        return activeRoleCodes(authentication).stream().anyMatch(EMPLOYEE_RECORD_EDIT_ROLES::contains);
    }

    private Set<String> activeRoleCodes(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) return Set.of();
        return assignmentRepository.findActiveAssignmentsByEmployee(employeeId).stream()
                .map(UserRoleAssignment::getRoleCode).collect(java.util.stream.Collectors.toSet());
    }

    /**
     * Does the caller hold an active role granting this permission at ALL_JCI scope? For organisation-wide (global) governance such as Leave policy configuration, which has no target
     * employee: an OFFICE / HO / SELF grant, and the inert REGION scope, never authorise it.
     */
    public boolean hasPermissionAllJci(Authentication authentication, String permissionCode) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return false;
        }
        return assignmentRepository.findActiveAssignmentsGrantingPermission(employeeId, permissionCode).stream()
                .anyMatch(grant -> grant.getScopeType() == ScopeType.ALL_JCI);
    }

    /** Does the caller hold an active role granting this permission, in a scope that covers targetEmployeeId? */
    public boolean hasPermissionInScope(Authentication authentication, String permissionCode, Long targetEmployeeId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null || targetEmployeeId == null) {
            return false;
        }
        List<UserRoleAssignment> grants = assignmentRepository.findActiveAssignmentsGrantingPermission(callerEmployeeId, permissionCode);
        for (UserRoleAssignment grant : grants) {
            if (scopeCovers(grant, callerEmployeeId, targetEmployeeId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * "Which offices can this caller see for this permission" - the one piece of scope
     * infrastructure list/dashboard surfaces (TDS Workspace batch entry lists, Employee
     * Declarations compliance, dashboard counts) need that {@link #hasPermissionInScope} doesn't
     * provide (that method answers for a single target employee, not "resolve the whole visible
     * set"). Built from the exact same per-grant switch {@link #scopeCovers} uses, so SELF and the
     * currently-inert REGION scope contribute nothing here either - consistently, not a gap this
     * method invents on its own.
     */
    public ScopedAccess resolveScopedAccess(Authentication authentication, String permissionCode) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return ScopedAccess.none();
        }
        List<UserRoleAssignment> grants = assignmentRepository.findActiveAssignmentsGrantingPermission(employeeId, permissionCode);
        Set<Long> officeIds = new HashSet<>();
        for (UserRoleAssignment grant : grants) {
            switch (grant.getScopeType()) {
                case ALL_JCI -> {
                    return ScopedAccess.allJci();
                }
                case OFFICE -> {
                    if (grant.getScopeValue() != null) {
                        officeIds.add(grant.getScopeValue());
                    }
                }
                case HO -> regionalOfficeRepository.findByOfficeType(OfficeType.HEAD_OFFICE)
                        .forEach(office -> officeIds.add(office.getId()));
                case SELF, REGION -> {
                    // Contribute nothing - SELF has no meaning for a list of employees other than
                    // the caller, and REGION is inert everywhere else in this codebase too.
                }
            }
        }
        return ScopedAccess.offices(officeIds);
    }

    /**
     * Does the caller hold an active role granting this permission at HO or ALL_JCI scope?
     * Post catalogue management is organisation-wide by nature; SELF, OFFICE, and the
     * currently-inert REGION scope are not sufficient to access the sanctioned-seat inventory
     * or its maker-checker workflow.  This is enforced here (read path) and at assignment time
     * in UserRoleAssignmentService.assign (write path).
     */
    public boolean hasPostManagementPermission(Authentication authentication, String permissionCode) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return false;
        }
        return !assignmentRepository
                .findActiveAssignmentsGrantingPermissionAtOrgScope(employeeId, permissionCode)
                .isEmpty();
    }

    /**
     * Employee-facing code variant for diagnostics/search endpoints. The browser never needs to know
     * a generated database id; the code is resolved server-side before applying the same scope rule.
     */
    public boolean hasPermissionInScopeByEmployeeCode(Authentication authentication, String permissionCode, String employeeCode) {
        if (employeeCode == null || employeeCode.isBlank()) {
            return false;
        }
        return employeeRepository.findByEmployeeCode(employeeCode.trim())
                .map(Employee::getId)
                .map(employeeId -> hasPermissionInScope(authentication, permissionCode, employeeId))
                .orElse(false);
    }

    private boolean scopeCovers(UserRoleAssignment grant, Long callerEmployeeId, Long targetEmployeeId) {
        return switch (grant.getScopeType()) {
            case ALL_JCI -> true;
            case SELF -> callerEmployeeId.equals(targetEmployeeId);
            case OFFICE -> grant.getScopeValue() != null && officeMatches(grant.getScopeValue(), targetEmployeeId);
            case HO -> targetIsHeadOffice(targetEmployeeId);
            case REGION -> false;
        };
    }

    private boolean officeMatches(Long officeId, Long targetEmployeeId) {
        return employeeRepository.findById(targetEmployeeId)
                .map(Employee::getRegionalOffice)
                .map(RegionalOffice::getId)
                .map(officeId::equals)
                .orElse(false);
    }

    private boolean targetIsHeadOffice(Long targetEmployeeId) {
        return employeeRepository.findById(targetEmployeeId)
                .map(Employee::getRegionalOffice)
                .map(RegionalOffice::getOfficeType)
                .map(type -> type == OfficeType.HEAD_OFFICE)
                .orElse(false);
    }
}
