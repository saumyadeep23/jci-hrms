package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.RpZoneCandidate;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface RpZoneCandidateRepository extends JpaRepository<RpZoneCandidate,Long>{
 List<RpZoneCandidate> findByCaseRecord_IdOrderBySeniorityRank(UUID caseId);
 boolean existsByCaseRecord_Id(UUID caseId);
}
