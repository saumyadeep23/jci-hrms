package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.SeniorityRegisterVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SeniorityRegisterVersionRepository extends JpaRepository<SeniorityRegisterVersion, UUID> {
    List<SeniorityRegisterVersion> findByRegister_IdOrderByVersionNumberDesc(Long registerId);
    Optional<SeniorityRegisterVersion> findByRegister_IdAndVersionTypeAndVersionNumber(Long registerId, String versionType, int versionNumber);
    int countByRegister_IdAndVersionType(Long registerId, String versionType);
}
