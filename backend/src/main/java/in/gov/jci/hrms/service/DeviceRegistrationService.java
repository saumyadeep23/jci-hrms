package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DeviceRegistrationRequest;
import in.gov.jci.hrms.dto.RegisteredDeviceResponse;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Self-service device registration: enforces the 2-active-device cap (PENDING_REVIEW + APPROVED)
 * and the replacement flow. Review/decision transitions (approve/reject/suspend/revoke) live in
 * RegisteredDeviceService instead - this class only ever creates PENDING_REVIEW rows or resets an
 * existing row back to PENDING_REVIEW on re-registration.
 */
@Service
@Transactional(readOnly = true)
public class DeviceRegistrationService {

    public static final int MAX_ACTIVE_DEVICES = 2;
    private static final List<DeviceApprovalStatus> ACTIVE_STATUSES = List.of(DeviceApprovalStatus.PENDING_REVIEW, DeviceApprovalStatus.APPROVED);

    private final RegisteredDeviceRepository registeredDeviceRepository;
    private final EmployeeRepository employeeRepository;

    public DeviceRegistrationService(RegisteredDeviceRepository registeredDeviceRepository, EmployeeRepository employeeRepository) {
        this.registeredDeviceRepository = registeredDeviceRepository;
        this.employeeRepository = employeeRepository;
    }

    @Transactional
    public RegisteredDeviceResponse register(Long employeeId, DeviceRegistrationRequest request) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));

        // Re-registering the same (employeeId, deviceIdentifier) pair - e.g. after a REJECTED/REVOKED
        // decision, or just resubmitting - resets it back to PENDING_REVIEW. It already occupies its
        // own cap slot, so the cap check below does not apply to this path.
        Optional<RegisteredDevice> existing = registeredDeviceRepository.findByEmployeeIdAndDeviceIdentifier(employeeId, request.deviceIdentifier());
        if (existing.isPresent()) {
            RegisteredDevice device = existing.get();
            device.reRegister(request.deviceName(), request.deviceType(), request.platform());
            attachPublicKeyIfSupplied(device, request);
            return RegisteredDeviceResponse.from(save(device));
        }

        List<RegisteredDevice> active = registeredDeviceRepository.findByEmployeeIdAndStatusIn(employeeId, ACTIVE_STATUSES);
        RegisteredDevice replaces = null;
        if (request.replacesDeviceId() != null || active.size() >= MAX_ACTIVE_DEVICES) {
            if (request.replacesDeviceId() == null) {
                throw new BusinessRuleViolationException("DEVICE_CAP_REACHED: this employee already has " + MAX_ACTIVE_DEVICES
                        + " active devices - name replacesDeviceId to register a replacement for one of them");
            }
            replaces = active.stream().filter(d -> d.getId().equals(request.replacesDeviceId())).findFirst()
                    .orElseThrow(() -> new BusinessRuleViolationException(
                            "DEVICE_REPLACES_NOT_ACTIVE: replacesDeviceId must name one of this employee's own active devices"));
        }

        RegisteredDevice device = new RegisteredDevice(employee, request.deviceName(), request.deviceType(), request.deviceIdentifier(), request.platform());
        device.setReplacesDevice(replaces);
        attachPublicKeyIfSupplied(device, request);
        return RegisteredDeviceResponse.from(save(device));
    }

    private void attachPublicKeyIfSupplied(RegisteredDevice device, DeviceRegistrationRequest request) {
        if (request.publicKeyBase64() != null && !request.publicKeyBase64().isBlank()) {
            if (request.keyAlgorithm() == null || request.keyAlgorithm().isBlank()) {
                throw new BusinessRuleViolationException("DEVICE_KEY_ALGORITHM_REQUIRED: keyAlgorithm is required when publicKeyBase64 is supplied");
            }
            device.attachPublicKey(request.publicKeyBase64().trim(), request.keyAlgorithm().trim());
        }
    }

    private RegisteredDevice save(RegisteredDevice device) {
        try {
            return registeredDeviceRepository.saveAndFlush(device);
        } catch (DataIntegrityViolationException ex) {
            throw new MasterDataConflictException("This device is already registered for this employee");
        }
    }
}
