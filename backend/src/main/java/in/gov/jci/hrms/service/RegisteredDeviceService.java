package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DeviceStatusUpdateRequest;
import in.gov.jci.hrms.dto.RegisteredDeviceResponse;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * ALMS operational gap #3 - device review/decision workflow (approve/reject/suspend/revoke).
 * Self-service registration lives in DeviceRegistrationService instead. Approving a non-mobile
 * device, or suspending/rejecting/revoking an employee's only APPROVED mobile device while another
 * APPROVED device remains, is blocked here - the active (APPROVED) set must always contain at
 * least one mobile device whenever it is non-empty. Nothing here is wired back into
 * MobilePunchService's device-identity check beyond the status values it already reads
 * (PunchIngestService.ingest, step 3).
 */
@Service
@Transactional(readOnly = true)
public class RegisteredDeviceService {

    private static final String ENTITY_NAME = "Registered Device";

    private final RegisteredDeviceRepository registeredDeviceRepository;
    private final EmployeeRepository employeeRepository;

    public RegisteredDeviceService(RegisteredDeviceRepository registeredDeviceRepository, EmployeeRepository employeeRepository) {
        this.registeredDeviceRepository = registeredDeviceRepository;
        this.employeeRepository = employeeRepository;
    }

    public List<RegisteredDeviceResponse> mine(Long employeeId) {
        return registeredDeviceRepository.findByEmployeeIdOrderByCreatedAtDesc(employeeId).stream()
                .map(RegisteredDeviceResponse::from).toList();
    }

    public List<RegisteredDeviceResponse> listAll() {
        return registeredDeviceRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(RegisteredDeviceResponse::from).toList();
    }

    @Transactional
    public RegisteredDeviceResponse updateStatus(Long id, DeviceStatusUpdateRequest request, Long reviewerEmployeeId) {
        RegisteredDevice device = registeredDeviceRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException(ENTITY_NAME, id));
        Instant now = Instant.now();

        switch (request.status()) {
            case APPROVED -> {
                Employee reviewer = employeeRepository.findById(reviewerEmployeeId)
                        .orElseThrow(() -> new EmployeeNotFoundException(reviewerEmployeeId));
                if (!device.isMobile() && !registeredDeviceRepository.existsByEmployeeIdAndStatusAndMobileTrueAndIdNot(
                        device.getEmployee().getId(), DeviceApprovalStatus.APPROVED, device.getId())) {
                    throw new BusinessRuleViolationException(
                            "MOBILE_DEVICE_REQUIRED: at least one of this employee's approved devices must be mobile - approve a mobile device first");
                }
                device.approve(reviewer, now);
                if (device.getPublicKey() != null && device.getCredentialId() == null) {
                    device.issueCredential(java.util.UUID.randomUUID(), now);
                }
                RegisteredDevice replaced = device.getReplacesDevice();
                if (replaced != null && replaced.getStatus() != DeviceApprovalStatus.SUSPENDED) {
                    // Suspension always wins: an admin-suspended device is never silently overridden
                    // just because its replacement got approved.
                    replaced.revoke();
                    registeredDeviceRepository.saveAndFlush(replaced);
                }
            }
            case REJECTED -> {
                Employee reviewer = employeeRepository.findById(reviewerEmployeeId)
                        .orElseThrow(() -> new EmployeeNotFoundException(reviewerEmployeeId));
                requireMobileSurvivesRemoval(device);
                device.reject(reviewer, now, request.reason());
            }
            case SUSPENDED -> {
                Employee reviewer = employeeRepository.findById(reviewerEmployeeId)
                        .orElseThrow(() -> new EmployeeNotFoundException(reviewerEmployeeId));
                requireMobileSurvivesRemoval(device);
                device.suspend(reviewer, now, request.reason());
            }
            case REVOKED -> {
                Employee reviewer = employeeRepository.findById(reviewerEmployeeId)
                        .orElseThrow(() -> new EmployeeNotFoundException(reviewerEmployeeId));
                requireMobileSurvivesRemoval(device);
                device.revoke(reviewer, now);
            }
            case PENDING_REVIEW -> throw new BusinessRuleViolationException(
                    "Cannot set a device back to PENDING_REVIEW through this endpoint - re-register it instead");
        }
        return RegisteredDeviceResponse.from(save(device));
    }

    /**
     * Blocks removing (reject/suspend/revoke) the employee's only APPROVED mobile device while
     * another APPROVED device remains - that would leave a non-empty active set with zero mobile
     * devices. Always allowed if it empties the active set entirely (zero devices is a valid state).
     */
    private void requireMobileSurvivesRemoval(RegisteredDevice device) {
        if (device.getStatus() != DeviceApprovalStatus.APPROVED || !device.isMobile()) {
            return;
        }
        List<RegisteredDevice> otherApproved = registeredDeviceRepository
                .findByEmployeeIdAndStatusIn(device.getEmployee().getId(), List.of(DeviceApprovalStatus.APPROVED))
                .stream().filter(d -> !d.getId().equals(device.getId())).toList();
        if (!otherApproved.isEmpty() && otherApproved.stream().noneMatch(RegisteredDevice::isMobile)) {
            throw new BusinessRuleViolationException(
                    "MOBILE_DEVICE_REQUIRED: cannot remove the only approved mobile device while a non-mobile device remains approved");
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
