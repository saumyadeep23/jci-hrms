package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BiometricPunchChallengeRequest;
import in.gov.jci.hrms.dto.BiometricPunchChallengeResponse;
import in.gov.jci.hrms.dto.BiometricPunchVerifyRequest;
import in.gov.jci.hrms.dto.MobilePunchResponse;
import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.entity.ChallengeType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.PunchRejectedException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.BiometricAttendanceGateService;
import in.gov.jci.hrms.service.BiometricChallengeService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.SecureRandom;

/**
 * Mobile-app-only entry point for the biometric attendance gate - there is deliberately no
 * browser/webcam equivalent. {@code /challenge} and {@code /verify} together implement the 8-point
 * gate (BiometricAttendanceGateService); the general "Facial &amp; Web Punch" path
 * (MobilePunchController) is untouched by this controller.
 */
@RestController
@RequestMapping("/api/v1/attendance/biometric-punch")
public class BiometricPunchController {

    private static final ChallengeType[] CHALLENGE_TYPES = ChallengeType.values();

    private final BiometricChallengeService challengeService;
    private final BiometricAttendanceGateService gateService;
    private final EmployeeRepository employeeRepository;
    private final RegisteredDeviceRepository deviceRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    public BiometricPunchController(BiometricChallengeService challengeService, BiometricAttendanceGateService gateService,
                                     EmployeeRepository employeeRepository, RegisteredDeviceRepository deviceRepository) {
        this.challengeService = challengeService;
        this.gateService = gateService;
        this.employeeRepository = employeeRepository;
        this.deviceRepository = deviceRepository;
    }

    @PostMapping("/challenge")
    @PreAuthorize("isAuthenticated()")
    public BiometricPunchChallengeResponse challenge(@Valid @RequestBody BiometricPunchChallengeRequest request, Authentication authentication) {
        Long employeeId = principal(authentication);
        Employee employee = employeeRepository.findById(employeeId).orElseThrow(() -> new EmployeeNotFoundException(employeeId));
        RegisteredDevice device = deviceRepository.findByEmployeeIdAndDeviceIdentifier(employeeId, request.deviceIdentifier())
                .orElseThrow(() -> new BusinessRuleViolationException("DEVICE_NOT_REGISTERED: this device is not registered to you"));
        ChallengeType challengeType = CHALLENGE_TYPES[secureRandom.nextInt(CHALLENGE_TYPES.length)];
        var issued = challengeService.issue(employee, device, request.sessionRef(), request.punchType(), challengeType);
        return new BiometricPunchChallengeResponse(issued.challengeId(), issued.nonce(), issued.challengeType(), issued.expiresAt());
    }

    @PostMapping("/verify")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MobilePunchResponse> verify(@Valid @RequestBody BiometricPunchVerifyRequest request, Authentication authentication) {
        Long employeeId = principal(authentication);
        PunchOutcome outcome = gateService.evaluate(employeeId, request);
        if (outcome.status() == PunchOutcome.Status.REJECTED) {
            throw new PunchRejectedException(outcome.code(), rejectionMessage(outcome.code()));
        }
        MobilePunchResponse response = MobilePunchResponse.from(outcome.punch());
        return outcome.status() == PunchOutcome.Status.ACCEPTED
                ? ResponseEntity.created(URI.create("/api/attendance/punch/" + response.id())).body(response)
                : ResponseEntity.ok(response);
    }

    /** Client-safe explanations for the biometric-gate-specific denial codes; MobilePunchService.rejectionMessage covers the general-pipeline ones this gate also delegates into. */
    private static String rejectionMessage(String code) {
        return switch (code) {
            case "BIOMETRIC_PROFILE_NOT_APPROVED" -> "Your biometric enrolment is not yet approved for attendance.";
            case "DEVICE_NOT_MOBILE" -> "Biometric attendance must be recorded from an approved mobile device.";
            case "NO_APPROVED_MOBILE_DEVICE" -> "You need at least one approved mobile device to use biometric attendance.";
            case "CHALLENGE_NOT_FOUND", "CHALLENGE_EXPIRED" -> "Your attendance challenge has expired - request a new one and try again.";
            case "CHALLENGE_SIGNATURE_INVALID" -> "Could not verify this device's credential for the challenge.";
            case "LIVENESS_FAILED" -> "Live verification failed - please try again in good lighting, following the on-screen prompt.";
            case "LIVENESS_PROVIDER_UNAVAILABLE" -> "Live verification is temporarily unavailable - please try again shortly.";
            case "LIVENESS_BURST_INVALID" -> "The live-capture images could not be read - please retake and try again.";
            case "LIVENESS_CAPTURE_WINDOW_INVALID" -> "The live capture took too long - request a new challenge and try again promptly.";
            case "ATTESTATION_FAILED" -> "This device failed an integrity check and cannot be used for biometric attendance.";
            case "DEVICE_NOT_REGISTERED" -> "Attendance must be recorded from a device registered to you.";
            case "DEVICE_NOT_APPROVED" -> "This device is not yet approved for attendance.";
            case "FACE_MISMATCH" -> "Face verification failed.";
            case "FACE_TEMPLATE_MISSING" -> "No approved biometric enrolment was found for you.";
            case "FACE_PROBE_INVALID" -> "The face verification data was not usable.";
            case "FACE_MATCH_PROVIDER_UNAVAILABLE" -> "Face verification is temporarily unavailable - please try again shortly.";
            default -> "The punch was refused.";
        };
    }

    private Long principal(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated principal has no employee identity for biometric attendance");
        }
        return employeeId;
    }
}
