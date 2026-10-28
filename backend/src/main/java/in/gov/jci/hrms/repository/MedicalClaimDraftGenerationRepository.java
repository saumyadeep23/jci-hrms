package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimDraftGeneration;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface MedicalClaimDraftGenerationRepository extends JpaRepository<MedicalClaimDraftGeneration, Long> {

    Optional<MedicalClaimDraftGeneration> findTopByClaim_IdOrderByIdDesc(Long claimId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from MedicalClaimDraftGeneration g where g.id = :id")
    Optional<MedicalClaimDraftGeneration> findByIdForUpdate(@Param("id") Long id);

    /** Abandoned-run recovery sweep: PENDING rows past their own deadline (a crash between phase 1 and phase 3). */
    List<MedicalClaimDraftGeneration> findByStatusAndPendingDeadlineAtBefore(
            in.gov.jci.hrms.entity.MedicalClaimDraftGenerationStatus status, Instant now);
}
