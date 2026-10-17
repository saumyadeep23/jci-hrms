package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.LeaveReconciliationAuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface LeaveReconciliationAuditRepository extends JpaRepository<LeaveReconciliationAuditEvent,Long>{
 List<LeaveReconciliationAuditEvent> findByReconciliationIdOrderByIdAsc(Long reconciliationId);
}
