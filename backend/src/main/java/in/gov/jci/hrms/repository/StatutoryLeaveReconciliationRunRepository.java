package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.StatutoryLeaveReconciliationRun; import org.springframework.data.jpa.repository.JpaRepository;
public interface StatutoryLeaveReconciliationRunRepository extends JpaRepository<StatutoryLeaveReconciliationRun,Long>{boolean existsByEmployeeIdAndLeaveTypeIdAndCycleYearAndHalfYear(Long employeeId,Long leaveTypeId,int year,short half);}
