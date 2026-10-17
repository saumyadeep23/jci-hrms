package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.CommutedLeaveClawback; import org.springframework.data.jpa.repository.JpaRepository; import java.util.Optional;
public interface CommutedLeaveClawbackRepository extends JpaRepository<CommutedLeaveClawback,Long>{Optional<CommutedLeaveClawback> findByApplicationId(Long id);}
