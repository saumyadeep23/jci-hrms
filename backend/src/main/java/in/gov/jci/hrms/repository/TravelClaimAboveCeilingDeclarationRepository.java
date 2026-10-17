package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaimAboveCeilingDeclaration;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TravelClaimAboveCeilingDeclarationRepository extends JpaRepository<TravelClaimAboveCeilingDeclaration, Long> {

    List<TravelClaimAboveCeilingDeclaration> findByClaim_IdOrderByDeclaredAtAsc(Long claimId);

    List<TravelClaimAboveCeilingDeclaration> findByClaim_IdAndCalculationSnapshot_Id(Long claimId, Long snapshotId);

    Optional<TravelClaimAboveCeilingDeclaration> findByClaim_IdAndCalculationSnapshot_IdAndComponentTypeAndLeg_Id(
            Long claimId, Long snapshotId, String componentType, Long legId);

    Optional<TravelClaimAboveCeilingDeclaration> findByClaim_IdAndCalculationSnapshot_IdAndComponentTypeAndStay_Id(
            Long claimId, Long snapshotId, String componentType, Long stayId);

    Optional<TravelClaimAboveCeilingDeclaration> findByClaim_IdAndCalculationSnapshot_IdAndComponentTypeAndDaClaimLine_Id(
            Long claimId, Long snapshotId, String componentType, Long daClaimLineId);
}
