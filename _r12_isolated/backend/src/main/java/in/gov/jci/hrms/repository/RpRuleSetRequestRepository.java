package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RpRuleSetRequest;
import in.gov.jci.hrms.entity.RpRuleSetRequestStatus;
import in.gov.jci.hrms.entity.RpRuleSetRequestType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RpRuleSetRequestRepository extends JpaRepository<RpRuleSetRequest, Long> {

    boolean existsByTargetRuleSet_IdAndStatus(Long targetRuleSetId, RpRuleSetRequestStatus status);

    @Query("""
            SELECT r FROM RpRuleSetRequest r
            WHERE (:status IS NULL OR r.status = :status)
              AND (:requestType IS NULL OR r.requestType = :requestType)
              AND (:submittedBy IS NULL OR r.submittedBy = :submittedBy)
            ORDER BY r.createdAt DESC
            """)
    Page<RpRuleSetRequest> search(
            @Param("status") RpRuleSetRequestStatus status,
            @Param("requestType") RpRuleSetRequestType requestType,
            @Param("submittedBy") String submittedBy,
            Pageable pageable);
}
