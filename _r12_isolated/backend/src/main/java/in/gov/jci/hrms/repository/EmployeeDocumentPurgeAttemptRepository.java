package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface EmployeeDocumentPurgeAttemptRepository extends JpaRepository<EmployeeDocumentPurgeAttempt,Long> {
 Optional<EmployeeDocumentPurgeAttempt> findByOperationId(UUID operationId);
 Optional<EmployeeDocumentPurgeAttempt> findTopByDispositionIdOrderByAttemptNumberDesc(Long dispositionId);
 Page<EmployeeDocumentPurgeAttempt> findByStorageOutcome(DocumentPurgeStorageOutcome outcome, Pageable pageable);
}
