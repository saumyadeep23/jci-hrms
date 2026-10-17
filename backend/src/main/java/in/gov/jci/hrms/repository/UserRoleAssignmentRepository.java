package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.UserRoleAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserRoleAssignmentRepository extends JpaRepository<UserRoleAssignment, Long> {

    List<UserRoleAssignment> findByUser_IdAndRevokedAtIsNull(Long userId);

    @Query(value = "SELECT ura.* FROM user_role_assignments ura "
            + "JOIN application_users au ON au.id = ura.user_id "
            + "WHERE au.employee_id = :employeeId AND ura.revoked_at IS NULL", nativeQuery = true)
    List<UserRoleAssignment> findActiveAssignmentsByEmployee(@Param("employeeId") Long employeeId);

    /** Backs GET /api/admin/users (USER_VIEW) - one query for every active assignment, grouped by user in the caller, instead of one query per row. */
    List<UserRoleAssignment> findByRevokedAtIsNull();

    List<UserRoleAssignment> findByUser_IdAndRoleCodeAndRevokedAtIsNull(Long userId, String roleCode);

    /** Global count, not per-user - backs the last-SYSTEM_ADMIN invariant (RBAC_SECURITY_REQUIREMENTS.md). */
    long countByRoleCodeAndRevokedAtIsNull(String roleCode);

    /**
     * Same count, but row-locked first (same FOR-UPDATE-subquery pattern this codebase already
     * uses for financial concurrency, e.g. JciEccsRecoveryService) - serializes concurrent
     * "revoke the last SYSTEM_ADMIN" attempts so the second transaction sees the first's committed
     * revocation before deciding, rather than both reading "2 active" and both proceeding.
     */
    @Query(value = "SELECT COUNT(*) FROM (SELECT id FROM user_role_assignments "
            + "WHERE role_code = :roleCode AND revoked_at IS NULL FOR UPDATE) locked_rows", nativeQuery = true)
    long countActiveByRoleCodeForUpdate(@Param("roleCode") String roleCode);

    /**
     * Centralized permission/scope evaluation (RbacSecurity, generalizing the existing isSelf
     * pattern per RBAC_SECURITY_REQUIREMENTS.md's "centralized scope evaluation" requirement):
     * every currently-active assignment for this employee whose role grants the given permission,
     * so the caller can then check each assignment's scope_type/scope_value against the target.
     */
    @Query(value = "SELECT ura.* FROM user_role_assignments ura "
            + "JOIN application_users au ON au.id = ura.user_id "
            + "JOIN role_permissions rp ON rp.role_code = ura.role_code "
            + "WHERE au.employee_id = :employeeId AND ura.revoked_at IS NULL AND rp.permission_code = :permissionCode",
            nativeQuery = true)
    List<UserRoleAssignment> findActiveAssignmentsGrantingPermission(@Param("employeeId") Long employeeId,
                                                                      @Param("permissionCode") String permissionCode);

    /**
     * Same as findActiveAssignmentsGrantingPermission but restricts to HO or ALL_JCI scope only.
     * Used by RbacSecurity.hasPostManagementPermission: post catalogue management requires an
     * organisation-level scope (HO or ALL_JCI); SELF, OFFICE, and the currently-inert REGION
     * are not sufficient.
     */
    @Query(value = "SELECT ura.* FROM user_role_assignments ura "
            + "JOIN application_users au ON au.id = ura.user_id "
            + "JOIN role_permissions rp ON rp.role_code = ura.role_code "
            + "WHERE au.employee_id = :employeeId AND ura.revoked_at IS NULL "
            + "AND rp.permission_code = :permissionCode "
            + "AND ura.scope_type IN ('HO', 'ALL_JCI')",
            nativeQuery = true)
    List<UserRoleAssignment> findActiveAssignmentsGrantingPermissionAtOrgScope(
            @Param("employeeId") Long employeeId,
            @Param("permissionCode") String permissionCode);

    /** Every permission code any of the employee's currently-active role assignments grants - backs GET /api/auth/me's "permissions" field. */
    @Query(value = "SELECT DISTINCT rp.permission_code FROM user_role_assignments ura "
            + "JOIN application_users au ON au.id = ura.user_id "
            + "JOIN role_permissions rp ON rp.role_code = ura.role_code "
            + "WHERE au.employee_id = :employeeId AND ura.revoked_at IS NULL",
            nativeQuery = true)
    List<String> findDistinctPermissionCodesForEmployee(@Param("employeeId") Long employeeId);

    /**
     * All active role assignments for a given employee and role code.
     * Used by LTC conflict-routing logic to check whether the applicant holds a specific HR role.
     */
    @Query(value = "SELECT ura.* FROM user_role_assignments ura "
            + "JOIN application_users au ON au.id = ura.user_id "
            + "WHERE au.employee_id = :employeeId AND ura.revoked_at IS NULL AND ura.role_code = :roleCode",
            nativeQuery = true)
    List<UserRoleAssignment> findActiveAssignmentsByEmployeeAndRole(@Param("employeeId") Long employeeId,
                                                                     @Param("roleCode") String roleCode);
}
