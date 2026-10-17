package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.SeniorityRepresentation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SeniorityRepresentationRepository extends JpaRepository<SeniorityRepresentation, Long> {
    List<SeniorityRepresentation> findByVersionId(UUID versionId);
    Optional<SeniorityRepresentation> findByVersionIdAndEmployee_Id(UUID versionId, Long employeeId);
    boolean existsByVersionIdAndStatusIn(UUID versionId, java.util.Collection<String> statuses);
}
