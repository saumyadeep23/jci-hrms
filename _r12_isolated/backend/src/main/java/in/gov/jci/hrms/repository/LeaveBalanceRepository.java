package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveBalance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface LeaveBalanceRepository extends JpaRepository<LeaveBalance, Long> {

    Optional<LeaveBalance> findByEmployeeIdAndLeaveTypeIdAndYear(Long employeeId, Long leaveTypeId, Integer year);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from LeaveBalance b where b.employee.id = :employeeId and b.leaveType.id = :leaveTypeId and b.year = :year")
    Optional<LeaveBalance> findForUpdate(@Param("employeeId") Long employeeId,
            @Param("leaveTypeId") Long leaveTypeId, @Param("year") Integer year);

    List<LeaveBalance> findByEmployeeId(Long employeeId);

    List<LeaveBalance> findByEmployeeIdAndYear(Long employeeId, Integer year);

    boolean existsByLeaveTypeId(Long leaveTypeId);

    List<LeaveBalance> findByLeaveTypeIdAndYearAndAuthorityState(Long leaveTypeId,Integer year,in.gov.jci.hrms.entity.LeaveAuthorityState state);
}
