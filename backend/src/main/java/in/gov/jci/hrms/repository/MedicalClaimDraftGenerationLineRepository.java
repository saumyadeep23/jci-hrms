package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimDraftGenerationLineRepository extends JpaRepository<MedicalClaimDraftGenerationLine, Long> {

    List<MedicalClaimDraftGenerationLine> findByGeneration_IdOrderByLineOrdinalAsc(Long generationId);

    Optional<MedicalClaimDraftGenerationLine> findByIdAndGeneration_Id(Long id, Long generationId);
}
