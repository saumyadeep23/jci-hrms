package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.TravelClaimBillArtifact;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface TravelClaimBillArtifactRepository extends JpaRepository<TravelClaimBillArtifact, Long> {
    Optional<TravelClaimBillArtifact> findFirstByClaim_IdAndCalculationSnapshot_IdOrderByGeneratedAtDesc(Long claimId, Long snapshotId);
}
