package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.EsbEventEvidence;
import org.springframework.data.jpa.repository.JpaRepository;
public interface EsbEventEvidenceRepository extends JpaRepository<EsbEventEvidence, Long> { java.util.List<EsbEventEvidence> findByEventLedgerId(Long eventId); }
