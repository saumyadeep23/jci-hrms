package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.TravelClaimTourLocation; import org.springframework.data.jpa.repository.JpaRepository; import java.util.*;
public interface TravelClaimTourLocationRepository extends JpaRepository<TravelClaimTourLocation,Long> { List<TravelClaimTourLocation> findByClaim_IdAndActiveTrueOrderBySequenceNoAsc(Long claimId); Optional<TravelClaimTourLocation> findByIdAndClaim_Id(Long id,Long claimId); Optional<TravelClaimTourLocation> findByIdAndClaim_IdAndActiveTrue(Long id,Long claimId); }
