package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ApplicationUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ApplicationUserRepository extends JpaRepository<ApplicationUser, Long> {

    Optional<ApplicationUser> findByEmployee_Id(Long employeeId);

    Optional<ApplicationUser> findByUsername(String username);

    /** The Forgot Password form asks for the employee's official email, which is authoritative even if a legacy username differs. */
    Optional<ApplicationUser> findByEmployee_OfficialEmailIgnoreCase(String officialEmail);

    boolean existsByUsername(String username);

    /**
     * Every active ApplicationUser currently holding an active (non-revoked) grant of this role
     * code - e.g. resolving the "Action required: Salary TDS preparation" email's FIN_ADMIN/
     * FIN_ADMIN_DISB recipients. Same native-join convention as UserRoleAssignmentRepository's
     * permission-resolution queries, just in the user -> role direction instead of role -> user.
     */
    @Query(value = "SELECT DISTINCT au.* FROM application_users au "
            + "JOIN user_role_assignments ura ON ura.user_id = au.id "
            + "WHERE ura.role_code = :roleCode AND ura.revoked_at IS NULL AND au.status = 'ACTIVE'",
            nativeQuery = true)
    List<ApplicationUser> findActiveUsersByRoleCode(@Param("roleCode") String roleCode);
}
