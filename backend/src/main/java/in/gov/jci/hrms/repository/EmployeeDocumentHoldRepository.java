package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;
public interface EmployeeDocumentHoldRepository extends JpaRepository<EmployeeDocumentHold,Long> {
 List<EmployeeDocumentHold> findByTargetDocumentIdAndStatusAndExpiresAtAfter(Long documentId, DocumentHoldStatus status, Instant now);
 List<EmployeeDocumentHold> findByTargetEmployeeIdAndStatusAndExpiresAtAfter(Long employeeId, DocumentHoldStatus status, Instant now);
 List<EmployeeDocumentHold> findByTargetDocumentTypeIdAndStatusAndExpiresAtAfter(Long documentTypeId, DocumentHoldStatus status, Instant now);
 Page<EmployeeDocumentHold> findByStatus(DocumentHoldStatus status, Pageable pageable);
}
