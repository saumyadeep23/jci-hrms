package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.SeniorityRegisterAudit;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SeniorityRegisterAuditRepository extends JpaRepository<SeniorityRegisterAudit, Long> {
    List<SeniorityRegisterAudit> findByRegisterIdOrderByOccurredAtDesc(Long registerId);
}
