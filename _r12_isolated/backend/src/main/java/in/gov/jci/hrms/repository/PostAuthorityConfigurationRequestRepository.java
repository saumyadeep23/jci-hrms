package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequest;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestStatus;
import in.gov.jci.hrms.entity.PostAuthorityType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface PostAuthorityConfigurationRequestRepository extends JpaRepository<PostAuthorityConfigurationRequest, Long> {

    Page<PostAuthorityConfigurationRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<PostAuthorityConfigurationRequest> findByStatusOrderByCreatedAtDesc(
            PostAuthorityConfigurationRequestStatus status, Pageable pageable);

    Page<PostAuthorityConfigurationRequest> findByAuthorityTypeOrderByCreatedAtDesc(
            PostAuthorityType authorityType, Pageable pageable);

    Page<PostAuthorityConfigurationRequest> findByPost_IdOrderByCreatedAtDesc(Long postId, Pageable pageable);

    boolean existsByPost_IdAndAuthorityTypeAndStatusIn(
            Long postId, PostAuthorityType authorityType, List<PostAuthorityConfigurationRequestStatus> statuses);

    long countByStatus(PostAuthorityConfigurationRequestStatus status);

    long countByRequestNumberStartingWith(String prefix);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM PostAuthorityConfigurationRequest r WHERE r.id = :id")
    Optional<PostAuthorityConfigurationRequest> findByIdWithLock(@Param("id") Long id);
}
