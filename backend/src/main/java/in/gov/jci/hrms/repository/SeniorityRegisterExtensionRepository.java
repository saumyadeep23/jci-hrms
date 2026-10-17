package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.SeniorityRegisterExtension;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SeniorityRegisterExtensionRepository extends JpaRepository<SeniorityRegisterExtension, Long> {
    List<SeniorityRegisterExtension> findByRegisterIdOrderByAuthorizedAtDesc(Long registerId);
}
