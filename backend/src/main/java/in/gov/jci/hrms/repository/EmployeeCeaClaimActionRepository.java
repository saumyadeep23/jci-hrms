package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.EmployeeCeaClaimAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EmployeeCeaClaimActionRepository extends JpaRepository<EmployeeCeaClaimAction, Long> {

    /** The Claim Log & Trail tab / Claim Register's per-claim audit logbook - chronological order. */
    List<EmployeeCeaClaimAction> findByClaim_IdOrderByActedAtAsc(Long claimId);
}
