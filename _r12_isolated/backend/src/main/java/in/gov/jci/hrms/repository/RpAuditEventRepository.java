package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RpAuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RpAuditEventRepository extends JpaRepository<RpAuditEvent, Long> {
}
