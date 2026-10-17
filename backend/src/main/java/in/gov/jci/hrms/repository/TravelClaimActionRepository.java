package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TravelClaimActionRepository extends JpaRepository<TravelClaimAction, Long> {

    List<TravelClaimAction> findByClaim_IdOrderByActedAtAsc(Long claimId);

    /** TA5 workspace filter: the most recent time a claim was (re-)forwarded to Finance. */
    Optional<TravelClaimAction> findTopByClaim_IdAndActionTypeInOrderByActedAtDesc(
            Long claimId, Collection<TravelClaimActionType> actionTypes);
}
