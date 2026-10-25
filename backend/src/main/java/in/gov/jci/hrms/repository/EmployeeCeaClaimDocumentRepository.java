package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.EmployeeCeaClaimDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EmployeeCeaClaimDocumentRepository extends JpaRepository<EmployeeCeaClaimDocument, Long> {

    List<EmployeeCeaClaimDocument> findByClaim_IdOrderByUploadedAtAsc(Long claimId);

    Optional<EmployeeCeaClaimDocument> findByIdAndClaim_Id(Long id, Long claimId);

    long countByClaim_Id(Long claimId);
}
