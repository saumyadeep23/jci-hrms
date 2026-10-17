package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PasswordCredential;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PasswordCredentialRepository extends JpaRepository<PasswordCredential, Long> {

    Optional<PasswordCredential> findByUser_Id(Long userId);

    boolean existsByUser_Id(Long userId);
}
