package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.StationLeaveStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;

/**
 * Single authoritative cross-request overlap rule. The employee row is locked before either
 * request family is inspected, so concurrent Leave/RH/Combined and independent Station Leave
 * submissions for the same employee cannot both pass a SELECT-then-write race. Drafts do not
 * reserve dates; rejected/cancelled requests release them. A system-linked Station Leave is
 * deliberately excluded because it is part of its parent absence, not an independent request.
 */
@Service
public class AbsenceConflictService {
    public static final String MESSAGE = "Another leave or Station Leave request already covers this date.";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Set<LeaveApplicationStatus> ACTIVE_LEAVE = Set.of(
            LeaveApplicationStatus.PENDING_APPROVAL, LeaveApplicationStatus.APPROVED);
    private static final Set<StationLeaveStatus> ACTIVE_STATION = Set.of(
            StationLeaveStatus.PENDING_VERIFICATION, StationLeaveStatus.BALANCE_HELD,
            StationLeaveStatus.SANCTIONED, StationLeaveStatus.RETURN_CONFIRMED);

    private in.gov.jci.hrms.repository.TourRequestRepository tours;
    @org.springframework.beans.factory.annotation.Autowired
    void setTours(in.gov.jci.hrms.repository.TourRequestRepository tours) { this.tours=tours; }

    private final EmployeeRepository employees;
    private final LeaveApplicationRepository leaves;
    private final StationLeaveRequestRepository stationLeaves;

    public AbsenceConflictService(EmployeeRepository employees, LeaveApplicationRepository leaves,
            StationLeaveRequestRepository stationLeaves) {
        this.employees = employees;
        this.leaves = leaves;
        this.stationLeaves = stationLeaves;
    }

    public void assertLeaveMayReserve(Long employeeId, LocalDate start, LocalDate end, Long ownLeaveId) {
        lock(employeeId);
        if(tours!=null) {
            var session = ownLeaveId == null ? in.gov.jci.hrms.entity.LeaveSession.FULL_DAY
                : leaves.findById(ownLeaveId).map(in.gov.jci.hrms.entity.LeaveApplication::getLeaveSession)
                    .orElse(in.gov.jci.hrms.entity.LeaveSession.FULL_DAY);
            int mask = session == in.gov.jci.hrms.entity.LeaveSession.FIRST_HALF ? 1
                : session == in.gov.jci.hrms.entity.LeaveSession.SECOND_HALF ? 2 : 3;
            for(var tour : tours.findByEmployeeIdOrderByCreatedAtDesc(employeeId)) {
                if(tour.getStatus()!=in.gov.jci.hrms.entity.TourRequestStatus.APPROVED && tour.getStatus()!=in.gov.jci.hrms.entity.TourRequestStatus.PENDING_APPROVAL) continue;
                LocalDate from = start.isAfter(tour.getStartDate()) ? start : tour.getStartDate();
                LocalDate to = end.isBefore(tour.getEndDate()) ? end : tour.getEndDate();
                for(LocalDate date=from;!date.isAfter(to);date=date.plusDays(1))
                    if((tour.sessionsOn(date)&mask)!=0) throw new BusinessRuleViolationException("An approved or pending tour already covers this leave session: "+tour.getRequestNumber());
            }
        }
        boolean leaveConflict = leaves.findConflicting(employeeId, start, end, ACTIVE_LEAVE).stream()
                .anyMatch(a -> ownLeaveId == null || !ownLeaveId.equals(a.getId()));
        Instant from = start.atStartOfDay(IST).toInstant();
        Instant until = end.plusDays(1).atStartOfDay(IST).toInstant();
        boolean independentStationConflict = stationLeaves.findConflicting(employeeId, from, until, ACTIVE_STATION)
                .stream().anyMatch(s -> s.getLinkedLeaveApplication() == null);
        if (leaveConflict || independentStationConflict) throw new BusinessRuleViolationException(MESSAGE);
    }

    public void assertIndependentStationMayReserve(Long employeeId, Instant departure, Instant returned, Long ownStationId) {
        lock(employeeId);
        LocalDate start = departure.atZone(IST).toLocalDate();
        LocalDate end = returned.minusNanos(1).atZone(IST).toLocalDate();
        boolean leaveConflict = !leaves.findConflicting(employeeId, start, end, ACTIVE_LEAVE).isEmpty();
        boolean stationConflict = stationLeaves.findConflicting(employeeId, departure, returned, ACTIVE_STATION).stream()
                .filter(s -> s.getLinkedLeaveApplication() == null)
                .anyMatch(s -> ownStationId == null || !ownStationId.equals(s.getId()));
        if (leaveConflict || stationConflict) throw new BusinessRuleViolationException(MESSAGE);
    }

    private void lock(Long employeeId) {
        employees.findForWorkflowUpdate(employeeId).orElseThrow(() -> new EmployeeNotFoundException(employeeId));
    }
}
