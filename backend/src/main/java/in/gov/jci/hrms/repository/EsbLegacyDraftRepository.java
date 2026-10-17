package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.EsbLegacyDraft;
import org.springframework.data.jpa.repository.JpaRepository;
public interface EsbLegacyDraftRepository extends JpaRepository<EsbLegacyDraft, Long> { java.util.List<EsbLegacyDraft> findByWorkflowStatusAndCreatedByNot(in.gov.jci.hrms.entity.EsbLegacyWorkflowStatus status,String createdBy); }
