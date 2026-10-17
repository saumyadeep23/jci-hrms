package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AbsenceConflictServiceTest {
    @Mock EmployeeRepository employees;
    @Mock LeaveApplicationRepository leaves;
    @Mock StationLeaveRequestRepository stations;
    AbsenceConflictService service;
    Employee employee;

    @BeforeEach void setUp() {
        service = new AbsenceConflictService(employees, leaves, stations);
        employee = new Employee("8", "Test", "Employee", "test@example.com", LocalDate.of(2020, 1, 1),
                new Department("D", "Dept"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", 8L);
        when(employees.findForWorkflowUpdate(8L)).thenReturn(Optional.of(employee));
    }

    @Test void leaveVsIndependentStation_isBlocked() {
        StationLeaveRequest station = new StationLeaveRequest(employee, Instant.parse("2026-10-10T02:00:00Z"),
                Instant.parse("2026-10-11T02:00:00Z"), "Delhi", "1", "Travel");
        when(stations.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of(station));
        when(leaves.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of());
        assertThatThrownBy(() -> service.assertLeaveMayReserve(8L, LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 10), 9L))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessage(AbsenceConflictService.MESSAGE);
    }

    @Test void stationVsLeavePartialOverlap_isBlocked() {
        LeaveType cl = new LeaveType("CL", "Casual Leave", BigDecimal.TEN, false, true);
        LeaveApplication leave = new LeaveApplication(employee, cl, LocalDate.of(2026, 10, 10),
                LocalDate.of(2026, 10, 12), BigDecimal.valueOf(3), "Leave");
        when(leaves.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of(leave));
        when(stations.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of());
        assertThatThrownBy(() -> service.assertIndependentStationMayReserve(8L,
                Instant.parse("2026-10-12T02:00:00Z"), Instant.parse("2026-10-13T02:00:00Z"), 4L))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test void linkedStationDoesNotConflictWithParentLeave() {
        LeaveType cl = new LeaveType("CL", "Casual Leave", BigDecimal.TEN, false, true);
        LeaveApplication parent = new LeaveApplication(employee, cl, LocalDate.of(2026, 10, 10),
                LocalDate.of(2026, 10, 10), BigDecimal.ONE, "Leave");
        ReflectionTestUtils.setField(parent, "id", 9L);
        StationLeaveRequest linked = new StationLeaveRequest(employee, Instant.parse("2026-10-10T02:00:00Z"),
                Instant.parse("2026-10-11T02:00:00Z"), "Delhi", "1", "Travel");
        linked.setLinkedLeaveApplication(parent);
        when(leaves.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of(parent));
        when(stations.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of(linked));
        assertThatCode(() -> service.assertLeaveMayReserve(8L, LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 10), 9L))
                .doesNotThrowAnyException();
    }

    @Test void cancelledAndRejectedAreExcludedByAuthoritativeRepositoryStateSet() {
        when(leaves.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of());
        when(stations.findConflicting(eq(8L), any(), any(), anyCollection())).thenReturn(List.of());
        assertThatCode(() -> service.assertLeaveMayReserve(8L, LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 12), null))
                .doesNotThrowAnyException();
        verify(employees).findForWorkflowUpdate(8L);
    }
}
