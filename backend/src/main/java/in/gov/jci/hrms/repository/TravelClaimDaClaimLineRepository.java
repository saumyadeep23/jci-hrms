package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaimDaClaimLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TravelClaimDaClaimLineRepository extends JpaRepository<TravelClaimDaClaimLine, Long> {

    List<TravelClaimDaClaimLine> findByClaim_IdOrderByTourDateAsc(Long claimId);

    Optional<TravelClaimDaClaimLine> findByIdAndClaim_Id(Long id, Long claimId);

    Optional<TravelClaimDaClaimLine> findByClaim_IdAndTourDate(Long claimId, LocalDate tourDate);
}
