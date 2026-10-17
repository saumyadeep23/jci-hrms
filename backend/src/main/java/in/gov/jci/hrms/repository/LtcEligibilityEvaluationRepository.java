package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcEligibilityEvaluation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LtcEligibilityEvaluationRepository extends JpaRepository<LtcEligibilityEvaluation, Long> {

    Page<LtcEligibilityEvaluation> findByEmployee_IdOrderByEvaluatedAtDesc(Long employeeId, Pageable pageable);
}
