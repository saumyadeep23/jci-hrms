package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostReconciliationEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PostReconciliationEvidenceRepository extends JpaRepository<PostReconciliationEvidence, Long> {

    List<PostReconciliationEvidence> findByRequest_IdOrderByUploadedAtAsc(Long requestId);
}
