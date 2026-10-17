package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.SanctionedGroupRequestStatus;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedScaleGroupRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SanctionedScaleGroupRequestRepository extends JpaRepository<SanctionedScaleGroupRequest, Long> {

    boolean existsByTargetGroup_IdAndStatus(Long groupId, SanctionedGroupRequestStatus status);

    long countByRequestNumberStartingWith(String prefix);

    @Query("""
        SELECT r FROM SanctionedScaleGroupRequest r
        WHERE (:status IS NULL OR r.status = :status)
          AND (:requestType IS NULL OR r.requestType = :requestType)
          AND (:submittedBy IS NULL OR r.submittedBy = :submittedBy)
          AND (:requestNumber IS NULL OR r.requestNumber = :requestNumber)
        ORDER BY r.createdAt DESC
        """)
    Page<SanctionedScaleGroupRequest> search(
            @Param("status") SanctionedGroupRequestStatus status,
            @Param("requestType") SanctionedGroupRequestType requestType,
            @Param("submittedBy") String submittedBy,
            @Param("requestNumber") String requestNumber,
            Pageable pageable);
}
