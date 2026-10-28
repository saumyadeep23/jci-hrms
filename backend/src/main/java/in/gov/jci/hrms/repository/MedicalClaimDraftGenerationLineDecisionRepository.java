package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationLineDecision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimDraftGenerationLineDecisionRepository
        extends JpaRepository<MedicalClaimDraftGenerationLineDecision, Long> {

    Optional<MedicalClaimDraftGenerationLineDecision> findByGenerationLine_Id(Long generationLineId);

    List<MedicalClaimDraftGenerationLineDecision> findByGenerationLine_Generation_Id(Long generationId);
}
