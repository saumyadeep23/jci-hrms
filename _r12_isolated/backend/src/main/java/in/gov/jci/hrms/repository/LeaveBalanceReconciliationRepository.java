package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.*;
public interface LeaveBalanceReconciliationRepository extends JpaRepository<LeaveBalanceReconciliation,Long>{
 Optional<LeaveBalanceReconciliation> findByEmployeeIdAndLeaveTypeIdAndBalanceYear(Long employeeId,Long leaveTypeId,Integer year);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select r from LeaveBalanceReconciliation r where r.id=:id")
 Optional<LeaveBalanceReconciliation> findForUpdate(@Param("id") Long id);
 List<LeaveBalanceReconciliation> findByStatusIn(Collection<LeaveReconciliationStatus> statuses);
 /** EL/HPL take-ons whose authoritative opening balance is still UNKNOWN (NULL): they must be supplied by HR before anything can be activated. */
 @Query("select r from LeaveBalanceReconciliation r where r.proposedOpeningBalance is null and r.status <> in.gov.jci.hrms.entity.LeaveReconciliationStatus.UNIFIED_ACTIVE and r.leaveType.code in ('EL','HPL')")
 List<LeaveBalanceReconciliation> findUnknownStatutoryBalances();
}
