package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.StationLeaveRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.time.Instant;
import java.util.Collection;
import in.gov.jci.hrms.entity.StationLeaveStatus;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StationLeaveRequestRepository extends JpaRepository<StationLeaveRequest, Long> {
    List<StationLeaveRequest> findByEmployeeIdOrderByDepartureAtDesc(Long employeeId);
    Optional<StationLeaveRequest> findByLinkedLeaveApplicationId(Long leaveApplicationId);
    List<StationLeaveRequest> findByCurrentAssignedToIdAndStatusOrderByDepartureAtAscCreatedAtAsc(Long employeeId, StationLeaveStatus status);
    List<StationLeaveRequest> findByDecidedByEmployeeIdOrderByUpdatedAtDesc(Long employeeId);

    @Query("select s from StationLeaveRequest s where s.employee.id = :employeeId "
            + "and s.status in :statuses and s.departureAt < :endExclusive and s.returnAt > :startInclusive")
    List<StationLeaveRequest> findConflicting(@Param("employeeId") Long employeeId,
            @Param("startInclusive") Instant startInclusive, @Param("endExclusive") Instant endExclusive,
            @Param("statuses") Collection<StationLeaveStatus> statuses);
}
