package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.DeviceRegistrationRequest;
import in.gov.jci.hrms.dto.DeviceStatusUpdateRequest;
import in.gov.jci.hrms.dto.RegisteredDeviceResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.DeviceRegistrationService;
import in.gov.jci.hrms.service.RegisteredDeviceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * ALMS operational gap #3 - device registration workflow (ESS &amp; Admin). Self-service endpoints
 * (register/mine) stay on {@code isAuthenticated()} - identity, not permission, is what matters
 * there, matching AttendanceIdentityController's own precedent for self-service biometric
 * enrolment. Admin review endpoints use the DB-backed {@code @rbac.hasPermission(...)} model
 * (restricted to SYSTEM_ADMIN/HR_ADMIN via DEVICE_REVIEW_*), replacing the legacy JWT-claim
 * {@code hasAnyRole(...)} check this controller used before V237.
 */
@RestController
@RequestMapping("/api/v1/attendance/devices")
public class RegisteredDeviceController {

    private final RegisteredDeviceService registeredDeviceService;
    private final DeviceRegistrationService deviceRegistrationService;

    public RegisteredDeviceController(RegisteredDeviceService registeredDeviceService, DeviceRegistrationService deviceRegistrationService) {
        this.registeredDeviceService = registeredDeviceService;
        this.deviceRegistrationService = deviceRegistrationService;
    }

    @PostMapping("/register")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<RegisteredDeviceResponse> register(@Valid @RequestBody DeviceRegistrationRequest request,
                                                                Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deviceRegistrationService.register(currentEmployeeId(authentication), request));
    }

    @GetMapping("/mine")
    @PreAuthorize("isAuthenticated()")
    public List<RegisteredDeviceResponse> mine(Authentication authentication) {
        return registeredDeviceService.mine(currentEmployeeId(authentication));
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'DEVICE_REVIEW_VIEW')")
    public List<RegisteredDeviceResponse> listAll() {
        return registeredDeviceService.listAll();
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("@rbac.hasPermission(authentication, 'DEVICE_REVIEW_APPROVE')")
    public RegisteredDeviceResponse updateStatus(@PathVariable Long id, @Valid @RequestBody DeviceStatusUpdateRequest request,
                                                   Authentication authentication) {
        return registeredDeviceService.updateStatus(id, request, currentEmployeeId(authentication));
    }

    private Long currentEmployeeId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Your token has no employee_id claim - cannot resolve your employee record");
        }
        return employeeId;
    }
}
