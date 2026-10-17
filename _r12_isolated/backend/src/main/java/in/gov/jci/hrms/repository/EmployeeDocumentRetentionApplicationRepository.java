package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface EmployeeDocumentRetentionApplicationRepository extends JpaRepository<EmployeeDocumentRetentionApplication,Long> {
 Optional<EmployeeDocumentRetentionApplication> findByDocumentIdAndPolicyRevisionId(Long documentId, Long policyRevisionId);
 Optional<EmployeeDocumentRetentionApplication> findTopByDocumentIdOrderByCalculatedAtDesc(Long documentId);
 Page<EmployeeDocumentRetentionApplication> findByEligibilityStatus(RetentionApplicationStatus status, Pageable pageable);
}
