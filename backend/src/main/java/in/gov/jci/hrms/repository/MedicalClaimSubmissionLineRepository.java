package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimSubmissionLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MedicalClaimSubmissionLineRepository extends JpaRepository<MedicalClaimSubmissionLine, Long> {

    List<MedicalClaimSubmissionLine> findBySubmission_IdOrderByIdAsc(Long submissionId);
}
