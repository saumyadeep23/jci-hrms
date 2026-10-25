package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimSubmission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimSubmissionRepository extends JpaRepository<MedicalClaimSubmission, Long> {

    List<MedicalClaimSubmission> findByClaim_IdOrderByVersionDesc(Long claimId);

    Optional<MedicalClaimSubmission> findTopByClaim_IdOrderByVersionDesc(Long claimId);

    /** Part A fix: historical PDFs/review screens must be able to select a SPECIFIC frozen version, not only the latest. */
    Optional<MedicalClaimSubmission> findByClaim_IdAndVersion(Long claimId, int version);
}
