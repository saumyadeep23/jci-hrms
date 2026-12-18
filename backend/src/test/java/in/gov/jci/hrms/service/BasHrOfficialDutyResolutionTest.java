package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BasPendingResolutionRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BasHrOfficialDutyResolutionTest {
    @Mock EmployeeRepository employees;
    @Mock MobilePunchRepository punches;
    @Mock DailyAttendanceRepository daily;
    @Mock LeaveApplicationRepository leaves;
    @Mock TourRequestRepository tours;
    @Mock HolidayRepository holidays;
    @Mock ShiftResolutionService shifts;
    @Mock AttendanceAuditService audit;
    @Mock AttendanceAggregationService aggregation;
    @Mock JdbcTemplate jdbc;
    @Mock BasOfficialDutyService duty;
    BasLogImportService service;
    LocalDate date = LocalDate.of(2026, 11, 26);
    Employee employee;
    BasPendingResolutionRequest request = new BasPendingResolutionRequest("OFFICIAL_DUTY", null, null, "Verified by HR", "Order 123");
    @BeforeEach void setup() {
        service = new BasLogImportService(employees, punches, daily, leaves, tours, holidays, shifts, audit, aggregation, jdbc, duty);
        employee = new Employee("2801", "Test", "Employee", "test@example.com", LocalDate.of(2020, 1, 1), new Department("IT", "IT"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", 1L);
        lenient().when(jdbc.queryForMap(anyString(), eq(10L))).thenReturn(Map.of("employee_id", 1L, "attendance_date", java.sql.Date.valueOf(date), "status", "PENDING_CLASSIFICATION"));
        lenient().when(employees.findById(1L)).thenReturn(Optional.of(employee));
    }
    @Test void recordsHrEvidenceAndRecalculatesWithoutTourOrFabricatedPunch() {
        when(duty.validateAndDescribe(1L, date, 9L, "Verified by HR", "Order 123")).thenReturn("Approval/order reference: Order 123\nHR remarks: Verified by HR");
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        service.resolvePending(10L, request, 9L);
        verify(jdbc).update(startsWith("UPDATE bas_import_rows"), eq("OFFICIAL_DUTY"), isNull(), contains("Order 123"), eq(9L), eq(10L));
        verify(aggregation).evaluateRecordedOfficialDuty(1L, date);
        verify(audit).record(eq("BAS_PENDING_RESOLVED"), eq(9L), eq(1L), eq(date), eq("BAS_IMPORT_ROW"), eq("10"), eq("OFFICIAL_DUTY"), contains("Order 123"));
        verifyNoInteractions(tours, punches);
    }
    @Test void rejectsConflictingSanctionedLeaveWithoutResolvingOrRecalculating() {
        when(leaves.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(1L, LeaveApplicationStatus.APPROVED, date, date))
                .thenReturn(List.of(mock(LeaveApplication.class)));
        assertThatThrownBy(() -> service.resolvePending(10L, request, 9L)).hasMessageContaining("conflicting leave");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verifyNoInteractions(aggregation, audit, tours, punches);
    }
    @Test void rejectsAlreadyResolvedRows() {
        when(jdbc.queryForMap(anyString(), eq(10L))).thenReturn(Map.of("status", "RESOLVED"));
        assertThatThrownBy(() -> service.resolvePending(10L, request, 9L)).hasMessageContaining("BAS_ROW_ALREADY_RESOLVED");
        verifyNoInteractions(duty, aggregation, audit, tours, punches);
    }
}
