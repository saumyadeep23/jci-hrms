package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RemittanceActionRepository extends JpaRepository<RemittanceAction, Long> {

    List<RemittanceAction> findByBatchIdOrderByActedAtAsc(Long batchId);

    List<RemittanceAction> findByItemIdOrderByActedAtAsc(Long itemId);
}
