package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DeviceRegistrationRequest;
import in.gov.jci.hrms.dto.RegisteredDeviceResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.DeviceType;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceRegistrationServiceTest {

    private static final Long EMPLOYEE_ID = 1L;
    private static final List<DeviceApprovalStatus> ACTIVE = List.of(DeviceApprovalStatus.PENDING_REVIEW, DeviceApprovalStatus.APPROVED);

    @Mock
    private RegisteredDeviceRepository registeredDeviceRepository;
    @Mock
    private EmployeeRepository employeeRepository;

    private DeviceRegistrationService service;
    private Employee employee;

    @BeforeEach
    void setUp() {
        service = new DeviceRegistrationService(registeredDeviceRepository, employeeRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Field Officer");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com",
                LocalDate.of(2024, 1, 15), department, designation);
        ReflectionTestUtils.setField(employee, "id", EMPLOYEE_ID);
        ReflectionTestUtils.setField(employee, "fullName", "Asha Rao");
    }

    private DeviceRegistrationRequest request(String identifier, DeviceType type, Long replacesDeviceId) {
        return new DeviceRegistrationRequest("Asha's Device", type, identifier, "Android 14", replacesDeviceId);
    }

    @Test
    void register_whenNewDeviceBelowCap_savesAsPendingReview() {
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        when(registeredDeviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "device-uuid-123")).thenReturn(Optional.empty());
        when(registeredDeviceRepository.findByEmployeeIdAndStatusIn(EMPLOYEE_ID, ACTIVE)).thenReturn(List.of());
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> {
            RegisteredDevice saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        RegisteredDeviceResponse response = service.register(EMPLOYEE_ID, request("device-uuid-123", DeviceType.ANDROID_MOBILE, null));

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.PENDING_REVIEW);
        assertThat(response.isMobile()).isTrue();
        assertThat(response.deviceIdentifier()).isEqualTo("device-uuid-123");
    }

    @Test
    void register_whenEmployeeMissing_throwsEmployeeNotFoundException() {
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.register(EMPLOYEE_ID, request("device-uuid-123", DeviceType.ANDROID_MOBILE, null)))
                .isInstanceOf(EmployeeNotFoundException.class);
    }

    @Test
    void register_whenReRegisteringAnExistingDevice_resetsToPendingReviewRegardlessOfCap() {
        RegisteredDevice existing = new RegisteredDevice(employee, "Old Name", DeviceType.ANDROID_MOBILE, "device-uuid-123", "Android 13");
        existing.revoke();
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        when(registeredDeviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "device-uuid-123")).thenReturn(Optional.of(existing));
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDeviceResponse response = service.register(EMPLOYEE_ID, request("device-uuid-123", DeviceType.ANDROID_MOBILE, null));

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.PENDING_REVIEW);
    }

    @Test
    void register_whenAtCapWithoutReplacesDeviceId_throws() {
        RegisteredDevice first = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-1", "Android");
        ReflectionTestUtils.setField(first, "id", 1L);
        RegisteredDevice second = new RegisteredDevice(employee, "Laptop", DeviceType.LAPTOP_DESKTOP_WEB, "device-2", "Windows");
        ReflectionTestUtils.setField(second, "id", 2L);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        when(registeredDeviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "device-3")).thenReturn(Optional.empty());
        when(registeredDeviceRepository.findByEmployeeIdAndStatusIn(EMPLOYEE_ID, ACTIVE)).thenReturn(List.of(first, second));

        assertThatThrownBy(() -> service.register(EMPLOYEE_ID, request("device-3", DeviceType.ANDROID_MOBILE, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("DEVICE_CAP_REACHED");
    }

    @Test
    void register_whenAtCapWithReplacesDeviceId_savesWithReplacesDeviceSet() {
        RegisteredDevice first = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-1", "Android");
        ReflectionTestUtils.setField(first, "id", 1L);
        RegisteredDevice second = new RegisteredDevice(employee, "Laptop", DeviceType.LAPTOP_DESKTOP_WEB, "device-2", "Windows");
        ReflectionTestUtils.setField(second, "id", 2L);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        when(registeredDeviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "device-3")).thenReturn(Optional.empty());
        when(registeredDeviceRepository.findByEmployeeIdAndStatusIn(EMPLOYEE_ID, ACTIVE)).thenReturn(List.of(first, second));
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDeviceResponse response = service.register(EMPLOYEE_ID, request("device-3", DeviceType.ANDROID_MOBILE, 2L));

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.PENDING_REVIEW);
        assertThat(response.replacesDeviceId()).isEqualTo(2L);
    }

    @Test
    void register_whenReplacesDeviceIdDoesNotNameAnActiveDeviceOfThisEmployee_throws() {
        RegisteredDevice first = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-1", "Android");
        ReflectionTestUtils.setField(first, "id", 1L);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        when(registeredDeviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "device-3")).thenReturn(Optional.empty());
        when(registeredDeviceRepository.findByEmployeeIdAndStatusIn(EMPLOYEE_ID, ACTIVE)).thenReturn(List.of(first));

        assertThatThrownBy(() -> service.register(EMPLOYEE_ID, request("device-3", DeviceType.ANDROID_MOBILE, 999L)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("DEVICE_REPLACES_NOT_ACTIVE");
    }
}
