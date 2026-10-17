package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcChangeRequestStatus;
import in.gov.jci.hrms.entity.LtcPolicyChangeRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LtcPolicyChangeRequestRepository extends JpaRepository<LtcPolicyChangeRequest, Long> {

    Page<LtcPolicyChangeRequest> findByStatus(LtcChangeRequestStatus status, Pageable pageable);

    Page<LtcPolicyChangeRequest> findBySubmittedBy(Long submittedBy, Pageable pageable);

    boolean existsByStatusAndTargetRuleId(LtcChangeRequestStatus status, Long ruleId);
}
