package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TravelClaimOvernightStayRepository extends JpaRepository<TravelClaimOvernightStay, Long> {

    List<TravelClaimOvernightStay> findByClaim_IdOrderBySequenceNoAsc(Long claimId);

    Optional<TravelClaimOvernightStay> findByIdAndClaim_Id(Long id, Long claimId);

    long countByClaim_Id(Long claimId);

    void deleteByClaim_Id(Long claimId);
}
