package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.WorkforceSeparationAuditEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WorkforceSeparationAuditRepository extends JpaRepository<WorkforceSeparationAuditEntry,Long> {
    List<WorkforceSeparationAuditEntry> findBySeparationRequestIdOrderByOccurredAtAsc(Long separationRequestId);
}
