package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TravelClaimJourneyLegRepository extends JpaRepository<TravelClaimJourneyLeg, Long> {

    List<TravelClaimJourneyLeg> findByClaim_IdOrderBySequenceNoAsc(Long claimId);

    Optional<TravelClaimJourneyLeg> findByIdAndClaim_Id(Long id, Long claimId);

    long countByClaim_Id(Long claimId);

    void deleteByClaim_Id(Long claimId);
}
