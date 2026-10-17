package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
public interface EmployeeDocumentDispositionRepository extends JpaRepository<EmployeeDocumentDisposition,Long> {
 Page<EmployeeDocumentDisposition> findByStatus(DocumentDispositionStatus status, Pageable pageable);
 boolean existsByDocumentIdAndStatus(Long documentId, DocumentDispositionStatus status);
}
