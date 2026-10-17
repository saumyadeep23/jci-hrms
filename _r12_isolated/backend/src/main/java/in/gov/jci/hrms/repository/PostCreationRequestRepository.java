package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostCreationRequest;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PostCreationRequestRepository extends JpaRepository<PostCreationRequest, Long> {

    Optional<PostCreationRequest> findByRequestNumber(String requestNumber);

    long countByRequestNumberStartingWith(String prefix);

    long countByStatus(PostCreationRequestStatus status);

    boolean existsByTargetPost_IdAndStatusIn(Long postId, java.util.List<PostCreationRequestStatus> statuses);

    @Query("SELECT r FROM PostCreationRequest r WHERE "
            + "(:status IS NULL OR r.status = :status) AND "
            + "(:requestType IS NULL OR r.requestType = :requestType) AND "
            + "(:submittedBy IS NULL OR r.submittedBy = :submittedBy) AND "
            + "(:requestNumber IS NULL OR r.requestNumber = :requestNumber)")
    Page<PostCreationRequest> search(@Param("status") PostCreationRequestStatus status,
                                      @Param("requestType") PostCreationRequestType requestType,
                                      @Param("submittedBy") String submittedBy,
                                      @Param("requestNumber") String requestNumber,
                                      Pageable pageable);
}
