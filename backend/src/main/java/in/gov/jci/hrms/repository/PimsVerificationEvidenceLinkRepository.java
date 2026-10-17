package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PimsVerificationEvidenceLink;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PimsVerificationEvidenceLinkRepository extends JpaRepository<PimsVerificationEvidenceLink, Long> {

    List<PimsVerificationEvidenceLink> findByVerification_IdAndUnlinkedAtIsNull(Long verificationId);

    Optional<PimsVerificationEvidenceLink> findByIdAndVerification_Id(Long id, Long verificationId);

    boolean existsByVerification_IdAndDocument_IdAndUnlinkedAtIsNull(Long verificationId, Long documentId);
}
