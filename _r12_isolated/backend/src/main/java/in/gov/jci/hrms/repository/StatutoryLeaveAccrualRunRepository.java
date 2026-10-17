package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.StatutoryLeaveAccrualRun; import org.springframework.data.jpa.repository.JpaRepository; import java.util.Optional;
public interface StatutoryLeaveAccrualRunRepository extends JpaRepository<StatutoryLeaveAccrualRun,Long>{Optional<StatutoryLeaveAccrualRun> findByLeaveTypeIdAndCycleYearAndHalfYear(Long typeId,int year,short half);}
