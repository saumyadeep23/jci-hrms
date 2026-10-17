package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostReconciliationRequest;
import in.gov.jci.hrms.entity.ReconciliationRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PostReconciliationRequestRepository extends JpaRepository<PostReconciliationRequest, Long> {

    Optional<PostReconciliationRequest> findByRequestNumber(String requestNumber);

    long countByRequestNumberStartingWith(String prefix);

    boolean existsByTargetPost_IdAndStatusIn(Long postId, List<ReconciliationRequestStatus> statuses);

    long countByStatusIn(List<ReconciliationRequestStatus> statuses);

    @Query("""
        SELECT r FROM PostReconciliationRequest r
        WHERE (:status IS NULL OR r.status = :status)
          AND (:postId IS NULL OR r.targetPost.id = :postId)
          AND (:submittedBy IS NULL OR r.submittedBy = :submittedBy)
        ORDER BY r.createdAt DESC
    """)
    Page<PostReconciliationRequest> search(
            @Param("status") ReconciliationRequestStatus status,
            @Param("postId") Long postId,
            @Param("submittedBy") String submittedBy,
            Pageable pageable);
}
