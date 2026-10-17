package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.RpCaseVacancySnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface RpCaseVacancySnapshotRepository extends JpaRepository<RpCaseVacancySnapshot, Long> {
    List<RpCaseVacancySnapshot> findByCaseRecord_Id(UUID caseId);
    boolean existsByCaseRecord_Id(UUID caseId);
}
