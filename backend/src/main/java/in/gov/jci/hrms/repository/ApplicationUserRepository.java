package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ApplicationUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ApplicationUserRepository extends JpaRepository<ApplicationUser, Long> {

    Optional<ApplicationUser> findByEmployee_Id(Long employeeId);

    Optional<ApplicationUser> findByUsername(String username);

    /** The Forgot Password form asks for the employee's official email, which is authoritative even if a legacy username differs. */
    Optional<ApplicationUser> findByEmployee_OfficialEmailIgnoreCase(String officialEmail);

    boolean existsByUsername(String username);
}
