package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaimDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TravelClaimDocumentRepository extends JpaRepository<TravelClaimDocument, Long> {

    List<TravelClaimDocument> findByClaim_IdOrderByUploadedAtAsc(Long claimId);

    Optional<TravelClaimDocument> findByIdAndClaim_Id(Long id, Long claimId);

    boolean existsByClaim_IdAndCategory(Long claimId, String category);

    boolean existsByClaim_IdAndCategoryAndLeg_Id(Long claimId, String category, Long legId);

    boolean existsByClaim_IdAndCategoryAndStay_Id(Long claimId, String category, Long stayId);
}
