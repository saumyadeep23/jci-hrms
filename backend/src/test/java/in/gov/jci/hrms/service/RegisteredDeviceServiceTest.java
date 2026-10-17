package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DeviceStatusUpdateRequest;
import in.gov.jci.hrms.dto.RegisteredDeviceResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.DeviceType;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegisteredDeviceServiceTest {

    private static final Long EMPLOYEE_ID = 1L;
    private static final Long APPROVER_ID = 2L;

    @Mock
    private RegisteredDeviceRepository registeredDeviceRepository;
    @Mock
    private EmployeeRepository employeeRepository;

    private RegisteredDeviceService service;
    private Employee employee;
    private Employee approver;

    @BeforeEach
    void setUp() {
        service = new RegisteredDeviceService(registeredDeviceRepository, employeeRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Field Officer");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com",
                LocalDate.of(2024, 1, 15), department, designation);
        ReflectionTestUtils.setField(employee, "id", EMPLOYEE_ID);
        ReflectionTestUtils.setField(employee, "fullName", "Asha Rao"); // DB-generated column, insertable=false - not set by the constructor

        approver = new Employee("EMP-002", "Rohit", "Sharma", "rohit.sharma@example.com",
                LocalDate.of(2023, 1, 15), department, designation);
        ReflectionTestUtils.setField(approver, "id", APPROVER_ID);
        ReflectionTestUtils.setField(approver, "fullName", "Rohit Sharma");
    }

    private RegisteredDevice mobileDevice() {
        RegisteredDevice device = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-uuid-123", "Android");
        ReflectionTestUtils.setField(device, "id", 10L);
        return device;
    }

    private RegisteredDevice desktopDevice() {
        RegisteredDevice device = new RegisteredDevice(employee, "Laptop", DeviceType.LAPTOP_DESKTOP_WEB, "device-uuid-456", "Windows");
        ReflectionTestUtils.setField(device, "id", 10L);
        return device;
    }

    @Test
    void mine_returnsOnlyThatEmployeesDevices() {
        RegisteredDevice device = mobileDevice();
        when(registeredDeviceRepository.findByEmployeeIdOrderByCreatedAtDesc(EMPLOYEE_ID)).thenReturn(List.of(device));

        List<RegisteredDeviceResponse> result = service.mine(EMPLOYEE_ID);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).employeeCode()).isEqualTo("EMP-001");
    }

    @Test
    void updateStatus_toApproved_setsReviewerApproverAndTimestamp() {
        RegisteredDevice device = mobileDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDeviceResponse response = service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), APPROVER_ID);

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.APPROVED);
        assertThat(response.approvedByName()).isEqualTo("Rohit Sharma");
        assertThat(response.approvedAt()).isNotNull();
        assertThat(response.reviewedByName()).isEqualTo("Rohit Sharma");
    }

    @Test
    void updateStatus_approvingNonMobileDeviceWithNoOtherApprovedMobileDevice_throws() {
        RegisteredDevice device = desktopDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.existsByEmployeeIdAndStatusAndMobileTrueAndIdNot(EMPLOYEE_ID, DeviceApprovalStatus.APPROVED, 10L))
                .thenReturn(false);

        assertThatThrownBy(() -> service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), APPROVER_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("MOBILE_DEVICE_REQUIRED");
    }

    @Test
    void updateStatus_approvingNonMobileDeviceWithAnotherApprovedMobileDevice_succeeds() {
        RegisteredDevice device = desktopDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.existsByEmployeeIdAndStatusAndMobileTrueAndIdNot(EMPLOYEE_ID, DeviceApprovalStatus.APPROVED, 10L))
                .thenReturn(true);
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDeviceResponse response = service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), APPROVER_ID);

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.APPROVED);
    }

    @Test
    void updateStatus_toRevoked_setsReviewer() {
        RegisteredDevice device = mobileDevice();
        device.approve(approver, java.time.Instant.now());
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.findByEmployeeIdAndStatusIn(EMPLOYEE_ID, List.of(DeviceApprovalStatus.APPROVED))).thenReturn(List.of(device));
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDeviceResponse response = service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.REVOKED, null), APPROVER_ID);

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.REVOKED);
        assertThat(response.reviewedByName()).isEqualTo("Rohit Sharma");
    }

    @Test
    void updateStatus_revokingOnlyApprovedMobileDeviceWhileDesktopRemainsApproved_throws() {
        RegisteredDevice mobile = mobileDevice();
        mobile.approve(approver, java.time.Instant.now());
        RegisteredDevice desktop = desktopDevice();
        ReflectionTestUtils.setField(desktop, "id", 11L);
        desktop.approve(approver, java.time.Instant.now());

        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(mobile));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.findByEmployeeIdAndStatusIn(EMPLOYEE_ID, List.of(DeviceApprovalStatus.APPROVED)))
                .thenReturn(List.of(mobile, desktop));

        assertThatThrownBy(() -> service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.REVOKED, null), APPROVER_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("MOBILE_DEVICE_REQUIRED");
    }

    @Test
    void updateStatus_toSuspended_requiresReason() {
        RegisteredDevice device = desktopDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));

        assertThatThrownBy(() -> service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.SUSPENDED, "  "), APPROVER_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("DEVICE_SUSPEND_REASON_REQUIRED");
    }

    @Test
    void updateStatus_toSuspended_withReason_succeeds() {
        RegisteredDevice device = desktopDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDeviceResponse response = service.updateStatus(10L,
                new DeviceStatusUpdateRequest(DeviceApprovalStatus.SUSPENDED, "Lost device reported"), APPROVER_ID);

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.SUSPENDED);
        assertThat(response.suspendedReason()).isEqualTo("Lost device reported");
    }

    @Test
    void updateStatus_toRejected_requiresReason() {
        RegisteredDevice device = desktopDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));

        assertThatThrownBy(() -> service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.REJECTED, null), APPROVER_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("DEVICE_REJECT_REASON_REQUIRED");
    }

    @Test
    void updateStatus_approvingReplacementDevice_revokesReplacedDevice() {
        RegisteredDevice oldDevice = mobileDevice();
        oldDevice.approve(approver, java.time.Instant.now());
        RegisteredDevice newDevice = new RegisteredDevice(employee, "New Phone", DeviceType.ANDROID_MOBILE, "device-uuid-789", "Android");
        ReflectionTestUtils.setField(newDevice, "id", 20L);
        newDevice.setReplacesDevice(oldDevice);

        when(registeredDeviceRepository.findById(20L)).thenReturn(Optional.of(newDevice));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        RegisteredDeviceResponse response = service.updateStatus(20L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), APPROVER_ID);

        assertThat(response.status()).isEqualTo(DeviceApprovalStatus.APPROVED);
        assertThat(oldDevice.getStatus()).isEqualTo(DeviceApprovalStatus.REVOKED);
    }

    @Test
    void updateStatus_approvingReplacementDevice_doesNotOverrideAnAlreadySuspendedDevice() {
        RegisteredDevice oldDevice = mobileDevice();
        oldDevice.approve(approver, java.time.Instant.now());
        oldDevice.suspend(approver, java.time.Instant.now(), "Reported lost");
        RegisteredDevice newDevice = new RegisteredDevice(employee, "New Phone", DeviceType.ANDROID_MOBILE, "device-uuid-789", "Android");
        ReflectionTestUtils.setField(newDevice, "id", 20L);
        newDevice.setReplacesDevice(oldDevice);

        when(registeredDeviceRepository.findById(20L)).thenReturn(Optional.of(newDevice));
        when(employeeRepository.findById(APPROVER_ID)).thenReturn(Optional.of(approver));
        when(registeredDeviceRepository.saveAndFlush(any(RegisteredDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(20L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), APPROVER_ID);

        assertThat(oldDevice.getStatus()).isEqualTo(DeviceApprovalStatus.SUSPENDED);
    }

    @Test
    void updateStatus_toPendingReview_throwsBusinessRuleViolationException() {
        RegisteredDevice device = mobileDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));

        assertThatThrownBy(() -> service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.PENDING_REVIEW, null), APPROVER_ID))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void updateStatus_whenDeviceMissing_throwsMasterDataNotFoundException() {
        when(registeredDeviceRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateStatus(99L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), APPROVER_ID))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void updateStatus_whenReviewerMissing_throwsEmployeeNotFoundException() {
        RegisteredDevice device = mobileDevice();
        when(registeredDeviceRepository.findById(10L)).thenReturn(Optional.of(device));
        when(employeeRepository.findById(anyLong())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateStatus(10L, new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), APPROVER_ID))
                .isInstanceOf(EmployeeNotFoundException.class);
    }
}
