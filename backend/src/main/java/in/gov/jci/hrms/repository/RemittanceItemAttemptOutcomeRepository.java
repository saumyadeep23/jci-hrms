package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceItemAttemptOutcome;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RemittanceItemAttemptOutcomeRepository extends JpaRepository<RemittanceItemAttemptOutcome, Long> {

    List<RemittanceItemAttemptOutcome> findByAttemptIdOrderByRecordedAtAsc(Long attemptId);
}
