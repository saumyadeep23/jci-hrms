package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimDocumentRepository extends JpaRepository<MedicalClaimDocument, Long> {

    List<MedicalClaimDocument> findByClaim_IdOrderByUploadedAtAsc(Long claimId);

    Optional<MedicalClaimDocument> findByIdAndClaim_Id(Long id, Long claimId);
}
