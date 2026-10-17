package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.StationLeaveRequestDto;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StationLeaveServiceTest {
    @Mock StationLeaveRequestRepository repository;
    @Mock EmployeeRepository employeeRepository;
    @Mock SupervisorResolutionService supervisorResolutionService;
    @Mock AbsenceConflictService conflictService;

    @Test
    void createAndSubmit_usesPermissionLifecycleWithoutAnyBalanceDependency() {
        Employee employee = employee();
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> { StationLeaveRequest value = inv.getArgument(0); ReflectionTestUtils.setField(value, "id", 7L); return value; });
        StationLeaveService service = service();
        Instant departure = Instant.parse("2026-10-02T04:30:00Z");
        var created = service.create(new StationLeaveRequestDto(departure, departure.plusSeconds(86400),
                "Delhi", "9999999999", "Weekend travel"), 1L);
        assertThat(created.status()).isEqualTo(StationLeaveStatus.DRAFT);
        ArgumentCaptor<StationLeaveRequest> captor = ArgumentCaptor.forClass(StationLeaveRequest.class);
        verify(repository).saveAndFlush(captor.capture());
        when(repository.findById(7L)).thenReturn(Optional.of(captor.getValue()));
        when(supervisorResolutionService.resolveSupervisor(1L)).thenReturn(Optional.of(
                new SupervisorResolutionService.SupervisorResolution(authority(), null)));
        assertThat(service.submit(7L, 1L).status()).isEqualTo(StationLeaveStatus.PENDING_VERIFICATION);
        verify(conflictService).assertIndependentStationMayReserve(eq(1L), eq(departure), any(), eq(7L));
        verify(employeeRepository).findById(1L);
    }

    @Test
    void grantDeemedPermission_createsSanctionedLinkedNonDebitRecordOnce() {
        Employee employee = employee();
        LeaveType cl = new LeaveType("CL", "Casual Leave", BigDecimal.valueOf(8), false, true);
        LeaveApplication leave = new LeaveApplication(employee, cl, LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 2), BigDecimal.ONE, "Travel");
        ReflectionTestUtils.setField(leave, "id", 11L);
        leave.setOutstationIntent(true);
        leave.setOutstationDepartureAt(Instant.parse("2026-10-01T12:00:00Z"));
        leave.setOutstationReturnAt(Instant.parse("2026-10-03T12:00:00Z"));
        leave.setOutstationAddress("Delhi");
        leave.setOutstationContact("9999999999");
        when(repository.findByLinkedLeaveApplicationId(11L)).thenReturn(Optional.empty());
        StationLeaveService service = service();
        service.grantDeemedPermission(leave, employee);
        ArgumentCaptor<StationLeaveRequest> captor = ArgumentCaptor.forClass(StationLeaveRequest.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(StationLeaveStatus.SANCTIONED);
        assertThat(captor.getValue().isDeemedGranted()).isTrue();
        assertThat(captor.getValue().getLinkedLeaveApplication()).isSameAs(leave);
    }

    @Test
    void repeatedGrant_isIdempotentAndRevokePreservesCancelledAuditRecord() {
        Employee employee = employee();
        LeaveType rh = new LeaveType("RH", "Restricted Holiday", BigDecimal.valueOf(2), false, true);
        LeaveApplication leave = new LeaveApplication(employee, rh, LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 2), BigDecimal.ONE, "Travel");
        ReflectionTestUtils.setField(leave, "id", 12L);
        leave.setOutstationIntent(true);
        leave.setOutstationDepartureAt(Instant.parse("2026-10-01T12:00:00Z"));
        leave.setOutstationReturnAt(Instant.parse("2026-10-03T12:00:00Z"));
        leave.setOutstationAddress("Delhi"); leave.setOutstationContact("9999999999");
        StationLeaveRequest existing = new StationLeaveRequest(employee, leave.getOutstationDepartureAt(),
                leave.getOutstationReturnAt(), "Delhi", "9999999999", "Travel");
        existing.setLinkedLeaveApplication(leave); existing.setStatus(StationLeaveStatus.SANCTIONED); existing.setDeemedGranted(true);
        when(repository.findByLinkedLeaveApplicationId(12L)).thenReturn(Optional.empty(), Optional.of(existing), Optional.of(existing));
        StationLeaveService service = service();
        service.grantDeemedPermission(leave, employee);
        service.grantDeemedPermission(leave, employee);
        verify(repository, times(1)).save(any());
        service.revokeDeemedPermission(leave, "Linked RH cancelled");
        assertThat(existing.getStatus()).isEqualTo(StationLeaveStatus.CANCELLED);
        assertThat(existing.getDecisionRemarks()).isEqualTo("Linked RH cancelled");
    }

    @Test
    void applyOutstationDetails_requiresCompleteDetailsOnlyWhenSelected() {
        Employee employee = employee();
        LeaveType rh = new LeaveType("RH", "Restricted Holiday", BigDecimal.valueOf(2), false, true);
        LeaveApplication leave = new LeaveApplication(employee, rh, LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 2), BigDecimal.ONE, "RH");
        StationLeaveService service = service();
        service.applyOutstationDetails(leave, false, null, null, null, null);
        assertThat(leave.isOutstationIntent()).isFalse();
        assertThatThrownBy(() -> service.applyOutstationDetails(leave, true, null, null, null, null))
                .isInstanceOf(in.gov.jci.hrms.exception.BusinessRuleViolationException.class)
                .hasMessageContaining("required");
    }

    private Employee employee() {
        Employee employee = new Employee("EMP-1", "Asha", "Rao", "asha@example.com", LocalDate.of(2020, 1, 1),
                new Department("D", "Department"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", 1L);
        return employee;
    }

    private Employee authority() {
        Employee employee = new Employee("EMP-2", "Bina", "Sen", "bina@example.com", LocalDate.of(2018, 1, 1),
                new Department("D2", "Authority"), new Designation("Manager"));
        ReflectionTestUtils.setField(employee, "id", 2L);
        return employee;
    }

    private StationLeaveService service() {
        return new StationLeaveService(repository, employeeRepository, supervisorResolutionService, conflictService);
    }
}
