package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LateCondonationEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LateCondonationEventRepository extends JpaRepository<LateCondonationEvent, Long> {
    List<LateCondonationEvent> findByCycleIdOrderByIdAsc(Long cycleId);
}
