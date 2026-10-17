package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveFinancialEvent;
import in.gov.jci.hrms.entity.LeaveFinancialEventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LeaveFinancialEventRepository extends JpaRepository<LeaveFinancialEvent,Long>{
 Optional<LeaveFinancialEvent> findBySourceTypeAndSourceIdAndEventKindAndStatusNot(String sourceType,Long sourceId,String eventKind,LeaveFinancialEventStatus status);
 List<LeaveFinancialEvent> findByEventKindInAndStatusAndPayrollRunIsNull(Collection<String> kinds,LeaveFinancialEventStatus status);
 List<LeaveFinancialEvent> findByPayrollRunIdAndEventKindIn(Long payrollRunId,Collection<String> kinds);
}
