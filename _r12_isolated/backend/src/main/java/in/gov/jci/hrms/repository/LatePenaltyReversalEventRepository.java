package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LatePenaltyReversalEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LatePenaltyReversalEventRepository extends JpaRepository<LatePenaltyReversalEvent, Long> {
    List<LatePenaltyReversalEvent> findByRequestIdOrderByIdAsc(Long requestId);
}
