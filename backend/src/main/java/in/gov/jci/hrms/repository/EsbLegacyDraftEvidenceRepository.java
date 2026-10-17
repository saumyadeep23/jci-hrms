package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.EsbLegacyDraftEvidence;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface EsbLegacyDraftEvidenceRepository extends JpaRepository<EsbLegacyDraftEvidence, Long> {
 List<EsbLegacyDraftEvidence> findByDraftId(Long draftId);
 boolean existsByDraftId(Long draftId);
 boolean existsByDraftIdAndOpeningLeaveBalanceSheetTrue(Long draftId);
}
