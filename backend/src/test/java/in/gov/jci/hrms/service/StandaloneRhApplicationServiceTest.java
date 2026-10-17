package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.HolidayResponse;
import in.gov.jci.hrms.dto.StandaloneRhApplicationRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StandaloneRhApplicationServiceTest {
    @Mock EmployeeRepository employeeRepository;
    @Mock LeaveTypeRepository leaveTypeRepository;
    @Mock HolidayRepository holidayRepository;
    @Mock HolidayService holidayService;
    @Mock LeaveApplicationRepository applicationRepository;
    @Mock LeaveBalanceRepository balanceRepository;
    @Mock RhApplicationWindowService windowService;
    @Mock StationLeaveService stationLeaveService;
    private StandaloneRhApplicationService service;
    private Employee employee;
    private LeaveType rh;
    private Holiday holiday;

    @BeforeEach
    void setUp() {
        service = new StandaloneRhApplicationService(employeeRepository, leaveTypeRepository, holidayRepository,
                holidayService, applicationRepository, balanceRepository, windowService, stationLeaveService);
        employee = new Employee("EMP-1", "Asha", "Rao", "asha@example.com", LocalDate.of(2020, 1, 1),
                new Department("D", "Department"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", 1L);
        rh = new LeaveType("RH", "Restricted Holiday", BigDecimal.valueOf(2), false, true);
        ReflectionTestUtils.setField(rh, "id", 2L);
        holiday = new Holiday(LocalDate.of(2026, 10, 20), "Notified RH", HolidayType.RESTRICTED);
        ReflectionTestUtils.setField(holiday, "id", 3L);
        lenient().when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        lenient().when(leaveTypeRepository.findByCode("RH")).thenReturn(Optional.of(rh));
        lenient().when(holidayRepository.findById(3L)).thenReturn(Optional.of(holiday));
        lenient().when(holidayService.getMyRestrictedHolidays(1L, 2026)).thenReturn(List.of(
                new HolidayResponse(3L, holiday.getHolidayDate(), holiday.getName(), HolidayType.RESTRICTED,
                        null, null, null)));
        lenient().when(applicationRepository.findByEmployeeId(1L)).thenReturn(List.of());
        lenient().when(balanceRepository.findForUpdate(1L, 2L, 2026))
                .thenReturn(Optional.of(new LeaveBalance(employee, rh, 2026, BigDecimal.valueOf(2))));
        lenient().when(applicationRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void create_persistsExactlyOneFullDayOnSelectedNotifiedDate() {
        var response = service.create(new StandaloneRhApplicationRequest(3L, "Observance", false, null, null, null, null), 1L);
        assertThat(response.startDate()).isEqualTo(holiday.getHolidayDate());
        assertThat(response.endDate()).isEqualTo(holiday.getHolidayDate());
        assertThat(response.totalDays()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(response.leaveSession()).isEqualTo(LeaveSession.FULL_DAY);
        assertThat(response.rhEntryId()).isEqualTo(3L);
        verify(stationLeaveService).applyOutstationDetails(any(LeaveApplication.class), eq(false),
                isNull(), isNull(), isNull(), isNull());
    }

    @Test
    void create_withOutstationDetails_reusesStationLeaveDomainMapping() {
        Instant departure = Instant.parse("2026-10-19T12:00:00Z");
        Instant returning = Instant.parse("2026-10-21T12:00:00Z");
        StandaloneRhApplicationRequest request = new StandaloneRhApplicationRequest(3L, "Observance", true,
                departure, returning, "Delhi", "9999999999");
        service.create(request, 1L);
        verify(stationLeaveService).applyOutstationDetails(any(LeaveApplication.class), eq(true),
                eq(departure), eq(returning), eq("Delhi"), eq("9999999999"));
    }

    @Test
    void create_expiredCraftedRequest_isRejectedBeforePersistence() {
        doThrow(new BusinessRuleViolationException(RhApplicationWindowService.EXPIRED_MESSAGE))
                .when(windowService).validate(1L, holiday.getHolidayDate());
        assertThatThrownBy(() -> service.create(
                new StandaloneRhApplicationRequest(3L, "Expired", false, null, null, null, null), 1L))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("within 3 working days");
        verify(applicationRepository, never()).saveAndFlush(any());
    }

    @Test
    void create_duplicateDate_isRejected() {
        LeaveApplication existing = new LeaveApplication(employee, rh, holiday.getHolidayDate(), holiday.getHolidayDate(),
                BigDecimal.ONE, "Existing", LeaveSession.FULL_DAY);
        existing.setStatus(LeaveApplicationStatus.APPROVED);
        when(applicationRepository.findByEmployeeId(1L)).thenReturn(List.of(existing));
        assertThatThrownBy(() -> service.create(new StandaloneRhApplicationRequest(3L, "Again", false, null, null, null, null), 1L))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("already exists");
    }

    @Test
    void create_thirdCommittedRh_isRejected() {
        LeaveApplication first = committed(LocalDate.of(2026, 1, 5));
        LeaveApplication second = committed(LocalDate.of(2026, 2, 5));
        when(applicationRepository.findByEmployeeId(1L)).thenReturn(List.of(first, second));
        assertThatThrownBy(() -> service.create(new StandaloneRhApplicationRequest(3L, "Third", false, null, null, null, null), 1L))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("annual entitlement");
    }

    private LeaveApplication committed(LocalDate date) {
        LeaveApplication application = new LeaveApplication(employee, rh, date, date, BigDecimal.ONE, "RH", LeaveSession.FULL_DAY);
        application.setStatus(LeaveApplicationStatus.APPROVED);
        return application;
    }
}
