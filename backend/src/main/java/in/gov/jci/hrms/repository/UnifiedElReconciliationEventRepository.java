package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.UnifiedElReconciliationEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface UnifiedElReconciliationEventRepository extends JpaRepository<UnifiedElReconciliationEvent, Long> {
    boolean existsByBaselineId(UUID baselineId);
}
