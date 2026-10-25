package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimAdmissibilityLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimAdmissibilityLineRepository extends JpaRepository<MedicalClaimAdmissibilityLine, Long> {

    List<MedicalClaimAdmissibilityLine> findBySubmissionLine_Submission_IdOrderByIdAsc(Long submissionId);

    Optional<MedicalClaimAdmissibilityLine> findBySubmissionLine_Id(Long submissionLineId);

    /** Bill Section's own queue: the admissibility lines for a claim's CURRENT (latest) submission. */
    List<MedicalClaimAdmissibilityLine> findBySubmissionLine_Submission_Claim_IdAndSubmissionLine_Submission_VersionOrderByIdAsc(
            Long claimId, int version);
}
