package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationDocumentResult;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MedicalClaimDraftGenerationDocumentResultRepository
        extends JpaRepository<MedicalClaimDraftGenerationDocumentResult, Long> {

    List<MedicalClaimDraftGenerationDocumentResult> findByGeneration_IdOrderByIdAsc(Long generationId);
}
