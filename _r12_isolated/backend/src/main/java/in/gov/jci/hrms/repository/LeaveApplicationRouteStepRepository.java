package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.LeaveApplicationRouteStep;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface LeaveApplicationRouteStepRepository extends JpaRepository<LeaveApplicationRouteStep,Long> {
 List<LeaveApplicationRouteStep> findByLeaveApplicationIdOrderBySequenceNo(Long id);
 List<LeaveApplicationRouteStep> findByStationLeaveRequestIdOrderBySequenceNo(Long id);
 boolean existsByLeaveApplicationId(Long id);
 boolean existsByStationLeaveRequestId(Long id);
}
