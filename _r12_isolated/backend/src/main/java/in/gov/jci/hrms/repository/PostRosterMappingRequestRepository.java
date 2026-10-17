package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostRosterMappingRequest;
import in.gov.jci.hrms.entity.PostRosterMappingRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface PostRosterMappingRequestRepository extends JpaRepository<PostRosterMappingRequest, Long> {

    Page<PostRosterMappingRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<PostRosterMappingRequest> findByStatusOrderByCreatedAtDesc(PostRosterMappingRequestStatus status, Pageable pageable);

    Page<PostRosterMappingRequest> findByPost_IdOrderByCreatedAtDesc(Long postId, Pageable pageable);

    boolean existsByPost_IdAndStatusIn(Long postId, List<PostRosterMappingRequestStatus> statuses);

    long countByStatus(PostRosterMappingRequestStatus status);

    long countByRequestNumberStartingWith(String prefix);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM PostRosterMappingRequest r WHERE r.id = :id")
    Optional<PostRosterMappingRequest> findByIdWithLock(@Param("id") Long id);
}
