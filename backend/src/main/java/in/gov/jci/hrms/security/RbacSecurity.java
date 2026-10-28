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
 * <p>Scope resolution (V270, office-access scope enforcement / VAPT VRA-H1): SELF and ALL_JCI are
 * fully general. OFFICE/REGION/HO are resolved LIVE from both the caller's and the target
 * employee's current place of posting ({@link OfficeHierarchyResolver#postingOfficeOf}) on every
 * check - never from a value frozen at assignment time ({@code UserRoleAssignment.scopeValue} is
 * no longer read for any scope type; {@code UserRoleAssignmentService.assign} rejects a non-null
 * value). OFFICE covers a target posted at the caller's own exact office. REGION covers the
 * caller's own region (their posting office if it's a REGIONAL_OFFICE, or that office's parent RO
 * if it's a SUBORDINATE_OFFICE) plus every SUBORDINATE_OFFICE sharing that RO - fails closed for an
 * HO-posted or hierarchy-unresolvable (WAREHOUSE/unposted) caller, never silently widening. HO
 * covers HEAD_OFFICE only, and now also requires the CALLER to be HO-posted (previously this never
 * checked the caller at all - the exact VRA-H1 gap). A null/unresolvable posting on either side
 * fails closed for OFFICE/REGION/HO; ALL_JCI/SELF are unaffected. See {@link OfficeHierarchyResolver}
 * for the posting/hierarchy resolution rules in full, including the DPC-posting fallback.
 */
@Component("rbac")
public class RbacSecurity {

    private final UserRoleAssignmentRepository assignmentRepository;
    private final EmployeeRepository employeeRepository;
    private final ApplicationUserRepository userRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;
    private final OfficeHierarchyResolver officeHierarchy;

    public RbacSecurity(UserRoleAssignmentRepository assignmentRepository, EmployeeRepository employeeRepository,
                         ApplicationUserRepository userRepository, RegionalOfficeRepository regionalOfficeRepository,
                         OfficeHierarchyResolver officeHierarchy) {
        this.assignmentRepository = assignmentRepository;
        this.employeeRepository = employeeRepository;
        this.userRepository = userRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
        this.officeHierarchy = officeHierarchy;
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

    /** Office coverage for actions authorized by effective post incumbency rather than an RBAC permission. */
    public boolean hasOfficeScope(Authentication authentication, Long targetEmployeeId) {
        Long caller = SecurityUtils.currentEmployeeId(authentication);
        return caller != null && targetEmployeeId != null
                && assignmentRepository.findActiveAssignmentsByEmployee(caller).stream()
                .anyMatch(grant -> scopeCovers(grant, caller, targetEmployeeId));
    }

    /** Explicit organization-wide scope for post-authority dashboards; incumbency must also be checked. */
    public boolean hasAllJciScope(Authentication authentication) {
        Long caller = SecurityUtils.currentEmployeeId(authentication);
        return caller != null && assignmentRepository.findActiveAssignmentsByEmployee(caller).stream()
                .anyMatch(grant -> grant.getScopeType() == ScopeType.ALL_JCI);
    }

    /** Does the caller hold ANY active role granting this permission, regardless of scope? */
    public boolean hasPermission(Authentication authentication, String permissionCode) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return false;
        }
        return !assignmentRepository.findActiveAssignmentsGrantingPermission(employeeId, permissionCode).isEmpty();
    }

    /**
     * Office-scope-aware replacement for the old flat "every operational HR role may search and
     * view the employee directory" check (VAPT VRA-H1): does the caller hold EMPLOYEE_DIRECTORY_VIEW
     * in a scope that covers targetEmployeeId? Used for the per-record directory reads (detail/360/
     * superannuation preview); the bare list endpoint uses {@link #resolveScopedAccess} instead,
     * since there is no single target to check there.
     */
    public boolean hasHrDirectoryRoleInScope(Authentication authentication, Long targetEmployeeId) {
        return hasPermissionInScope(authentication, RbacPermission.EMPLOYEE_DIRECTORY_VIEW, targetEmployeeId);
    }

    /** Office-scope-aware: holds EMPLOYEE_RECORD_EDIT in a scope covering targetEmployeeId, and is not editing themselves. */
    public boolean mayEditAnotherEmployeeRecord(Authentication authentication, Long targetEmployeeId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null || targetEmployeeId == null || callerEmployeeId.equals(targetEmployeeId)) {
            return false;
        }
        return hasPermissionInScope(authentication, RbacPermission.EMPLOYEE_RECORD_EDIT, targetEmployeeId);
    }

    /**
     * VAPT remediation (RVAPT-H2/SEC-027, re-scoped for VRA-H1): PAN/bank-account-number unmasking
     * requires a dedicated EMPLOYEE_PII_UNMASK_VIEW permission AND office-scope coverage of the
     * target - holding EMPLOYEE_RECORD_EDIT or EMPLOYEE_DIRECTORY_VIEW alone is not sufficient.
     * True for self regardless of scope/permission - viewing your own PII is never masked.
     */
    public boolean mayViewUnmaskedEmployeePii(Authentication authentication, Long targetEmployeeId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null || targetEmployeeId == null) {
            return false;
        }
        if (callerEmployeeId.equals(targetEmployeeId)) {
            return true;
        }
        return hasPermissionInScope(authentication, RbacPermission.EMPLOYEE_PII_UNMASK_VIEW, targetEmployeeId);
    }

    /**
     * Does the caller hold an active role granting this permission at ALL_JCI scope? For
     * organisation-wide (global) governance such as Leave policy configuration, which has no
     * target employee: an OFFICE / HO / SELF / REGION grant never authorises it, regardless of how
     * broad that grant's resolved office set happens to be.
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
     * Declarations compliance, dashboard counts, the Employee Directory list) need that
     * {@link #hasPermissionInScope} doesn't provide (that method answers for a single target
     * employee, not "resolve the whole visible set"). Mirrors the same live-posting resolution
     * {@link #scopeCovers} uses; SELF contributes nothing here (it has no meaning for a list of
     * employees other than the caller), and REGION/HO/OFFICE each fail closed (contribute nothing)
     * rather than widen access when the caller's own posting doesn't fit.
     */
    public ScopedAccess resolveScopedAccess(Authentication authentication, String permissionCode) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            return ScopedAccess.none();
        }
        List<UserRoleAssignment> grants = assignmentRepository.findActiveAssignmentsGrantingPermission(employeeId, permissionCode);
        RegionalOffice callerOffice = postingOfficeOf(employeeId);
        Set<Long> officeIds = new HashSet<>();
        for (UserRoleAssignment grant : grants) {
            switch (grant.getScopeType()) {
                case ALL_JCI -> {
                    return ScopedAccess.allJci();
                }
                case OFFICE -> {
                    // Live posting, not a value frozen at assignment time - a transfer moves this
                    // grant's reach automatically, re-resolved on every call.
                    if (callerOffice != null) {
                        officeIds.add(callerOffice.getId());
                    }
                }
                case REGION -> {
                    if (callerOffice != null && officeHierarchy.isRegionEligible(callerOffice)) {
                        officeIds.addAll(officeHierarchy.regionGroupOfficeIds(callerOffice));
                    }
                    // Fails closed (contributes nothing) for an HO-posted or hierarchy-unresolvable caller.
                }
                case HO -> {
                    if (officeHierarchy.isHeadOffice(callerOffice)) {
                        regionalOfficeRepository.findByOfficeType(OfficeType.HEAD_OFFICE)
                                .forEach(office -> officeIds.add(office.getId()));
                    }
                    // Fails closed (contributes nothing) for a non-HO-posted caller - unlike before,
                    // this now actually checks the caller's own posting rather than only the target's.
                }
                case SELF -> {
                    // Contributes nothing to a list of employees other than the caller.
                }
            }
        }
        return ScopedAccess.offices(officeIds);
    }

    /**
     * Does the caller hold an active role granting this permission at HO or ALL_JCI scope?
     * Post catalogue management is organisation-wide by nature; SELF, OFFICE, and REGION are not
     * sufficient to access the sanctioned-seat inventory or its maker-checker workflow.  This is
     * enforced here (read path) and at assignment time in UserRoleAssignmentService.assign (write
     * path).
     *
     * <p><b>Deliberately unchanged, known conflict (office-access scope enforcement, D3):</b> this
     * method treats a bare {@code HO}-scope grant as a stand-in for "organisation-wide, because post
     * data has no per-office partitioning," NOT "HO office only" - it does not check the grant
     * holder's own posting the way {@link #scopeCovers}/{@link #resolveScopedAccess} now do for
     * every other HO-scoped permission. Left as-is on purpose; see the Post Management HO-semantics
     * conflict noted in docs/security/VAPT_READINESS_ASSESSMENT.md and
     * docs/security/JCI_HRMS_ROLE_ACCESS_MATRIX.md.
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

    /**
     * OFFICE/REGION/HO now resolve against BOTH the caller's and the target's own live posting
     * (via {@link OfficeHierarchyResolver}) - previously HO/OFFICE only ever looked at the target's
     * office, never the caller's, which is exactly the VRA-H1 gap this closes. A null/unresolvable
     * posting on either side fails closed for these three scopes; ALL_JCI/SELF are unaffected.
     */
    private boolean scopeCovers(UserRoleAssignment grant, Long callerEmployeeId, Long targetEmployeeId) {
        return switch (grant.getScopeType()) {
            case ALL_JCI -> true;
            case SELF -> callerEmployeeId.equals(targetEmployeeId);
            case OFFICE -> {
                RegionalOffice callerOffice = postingOfficeOf(callerEmployeeId);
                RegionalOffice targetOffice = postingOfficeOf(targetEmployeeId);
                yield callerOffice != null && targetOffice != null && callerOffice.getId().equals(targetOffice.getId());
            }
            case REGION -> {
                RegionalOffice callerOffice = postingOfficeOf(callerEmployeeId);
                RegionalOffice targetOffice = postingOfficeOf(targetEmployeeId);
                yield callerOffice != null && targetOffice != null
                        && officeHierarchy.isRegionEligible(callerOffice)
                        && officeHierarchy.regionGroupOfficeIds(callerOffice).contains(targetOffice.getId());
            }
            case HO -> {
                RegionalOffice callerOffice = postingOfficeOf(callerEmployeeId);
                RegionalOffice targetOffice = postingOfficeOf(targetEmployeeId);
                yield officeHierarchy.isHeadOffice(callerOffice) && officeHierarchy.isHeadOffice(targetOffice);
            }
        };
    }

    /** The employee's current place of posting (RO directly, or via their DPC), or null if unresolvable. */
    private RegionalOffice postingOfficeOf(Long employeeId) {
        return employeeId == null ? null
                : employeeRepository.findById(employeeId).map(officeHierarchy::postingOfficeOf).orElse(null);
    }
}
