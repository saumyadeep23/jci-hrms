package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MedicalClaimActionRepository extends JpaRepository<MedicalClaimAction, Long> {

    List<MedicalClaimAction> findByClaim_IdOrderByActedAtAsc(Long claimId);
}
