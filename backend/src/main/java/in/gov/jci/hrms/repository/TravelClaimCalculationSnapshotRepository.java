package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TravelClaimCalculationSnapshotRepository extends JpaRepository<TravelClaimCalculationSnapshot, Long> {

    List<TravelClaimCalculationSnapshot> findByClaim_IdOrderBySnapshotVersionDesc(Long claimId);
}
