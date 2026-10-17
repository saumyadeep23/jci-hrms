package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.SeniorityRegister;
import in.gov.jci.hrms.entity.SeniorityRegisterStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SeniorityRegisterRepository extends JpaRepository<SeniorityRegister, Long> {
    boolean existsByUnitCode(String unitCode);
    Optional<SeniorityRegister> findByUnitCode(String unitCode);
    List<SeniorityRegister> findByStatus(SeniorityRegisterStatus status);
    List<SeniorityRegister> findByCadreCode(String cadreCode);
}
