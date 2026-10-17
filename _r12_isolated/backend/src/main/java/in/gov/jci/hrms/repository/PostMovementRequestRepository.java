package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostMovementRequest;
import in.gov.jci.hrms.entity.PostMovementRequestStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PostMovementRequestRepository extends JpaRepository<PostMovementRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM PostMovementRequest r JOIN FETCH r.employee LEFT JOIN FETCH r.sourcePost LEFT JOIN FETCH r.destinationPost WHERE r.id = :id")
    Optional<PostMovementRequest> findByIdWithLock(@Param("id") Long id);

    Page<PostMovementRequest> findByStatusIn(List<PostMovementRequestStatus> statuses, Pageable pageable);

    Page<PostMovementRequest> findByEmployee_Id(Long employeeId, Pageable pageable);

    Page<PostMovementRequest> findBySourcePost_IdOrDestinationPost_Id(Long sourcePostId, Long destPostId, Pageable pageable);

    List<PostMovementRequest> findByEmployee_IdAndStatusIn(Long employeeId, List<PostMovementRequestStatus> statuses);

    long countByRequestNumberStartingWith(String prefix);
}
