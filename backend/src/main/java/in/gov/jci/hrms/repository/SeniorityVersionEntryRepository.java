package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.SeniorityVersionEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SeniorityVersionEntryRepository extends JpaRepository<SeniorityVersionEntry, Long> {
    List<SeniorityVersionEntry> findByVersion_IdOrderBySeniorityRank(UUID versionId);
    Optional<SeniorityVersionEntry> findByVersion_IdAndEmployee_Id(UUID versionId, Long employeeId);
    long countByVersion_Id(UUID versionId);
}
