package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecision;
import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecisionType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimAuthorityDecisionRepository extends JpaRepository<MedicalClaimAuthorityDecision, Long> {

    List<MedicalClaimAuthorityDecision> findBySanction_IdOrderByIdAsc(Long sanctionId);

    /** Test/cleanup convenience: every decision for every sanction ever recorded against a claim, via a real DB join (not lazy association traversal). */
    List<MedicalClaimAuthorityDecision> findBySanction_Claim_Id(Long claimId);

    Optional<MedicalClaimAuthorityDecision> findBySanction_IdAndDecisionTypeIn(Long sanctionId, List<MedicalClaimAuthorityDecisionType> types);
}
