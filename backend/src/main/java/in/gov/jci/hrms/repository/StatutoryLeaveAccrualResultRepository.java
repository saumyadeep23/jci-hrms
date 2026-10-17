package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.StatutoryLeaveAccrualResult; import org.springframework.data.jpa.repository.JpaRepository;
public interface StatutoryLeaveAccrualResultRepository extends JpaRepository<StatutoryLeaveAccrualResult,Long>{boolean existsByEmployeeIdAndLeaveTypeIdAndCycleYearAndHalfYear(Long employeeId,Long typeId,int year,short half);}
