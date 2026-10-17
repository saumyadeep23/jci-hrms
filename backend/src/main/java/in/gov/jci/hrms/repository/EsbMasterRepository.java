package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.EsbMaster;
import org.springframework.data.jpa.repository.JpaRepository;
public interface EsbMasterRepository extends JpaRepository<EsbMaster, Long> {
 boolean existsByEmployeeIdAndActiveTrue(Long employeeId);
 java.util.Optional<EsbMaster> findByEmployeeIdAndActiveTrue(Long employeeId);
 java.util.List<EsbMaster> findByActiveTrue();
}
