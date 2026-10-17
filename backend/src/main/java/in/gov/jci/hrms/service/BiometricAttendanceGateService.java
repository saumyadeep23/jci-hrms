package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BiometricPunchVerifyRequest;
import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.dto.PunchSubmission;
import in.gov.jci.hrms.entity.BiometricReviewStatus;
import in.gov.jci.hrms.entity.ChallengeType;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * The mobile-app-only biometric attendance gate: all 8 checks from the acceptance spec must pass,
 * in order, before any attendance is created. This is a pre-check layered IN FRONT of the existing
 * PunchIngestService pipeline, not a rewrite of it - on success it delegates to
 * PunchSubmissionService.submit() exactly as MobilePunchService (the general punch path) already
 * does, so idempotency, duplicate-window, geofence/shift attribution, and DailyAttendance sync are
 * never duplicated. On any failure it writes exactly the same REJECTED MobilePunch evidence a
 * general-pipeline rejection would (PunchIngestService.rejectPreGate) and returns without ever
 * creating attendance - "log denied attempts without recording attendance" is one code path, not two.
 */
@Service
@Transactional(readOnly = true)
public class BiometricAttendanceGateService {

    private final FaceTemplateService faceTemplateService;
    private final RegisteredDeviceRepository deviceRepository;
    private final BiometricChallengeService challengeService;
    private final LivenessProvider livenessProvider;
    private final FaceMatchProvider faceMatchProvider;
    private final AttestationProvider attestationProvider;
    private final AttendancePolicyService policyService;
    private final PunchIngestService ingestService;
    private final PunchSubmissionService submissionService;

    public BiometricAttendanceGateService(FaceTemplateService faceTemplateService, RegisteredDeviceRepository deviceRepository,
                                           BiometricChallengeService challengeService, LivenessProvider livenessProvider, FaceMatchProvider faceMatchProvider,
                                           AttestationProvider attestationProvider, AttendancePolicyService policyService, PunchIngestService ingestService,
                                           PunchSubmissionService submissionService) {
        this.faceTemplateService = faceTemplateService;
        this.deviceRepository = deviceRepository;
        this.challengeService = challengeService;
        this.livenessProvider = livenessProvider;
        this.faceMatchProvider = faceMatchProvider;
        this.attestationProvider = attestationProvider;
        this.policyService = policyService;
        this.ingestService = ingestService;
        this.submissionService = submissionService;
    }

    @Transactional
    public PunchOutcome evaluate(Long employeeId, BiometricPunchVerifyRequest request) {
        AttendancePolicyService.Policy policy = policyService.current();
        PunchSubmission submission = new PunchSubmission(request.clientUuid(), request.punchTime(), request.punchType(), request.latitude(),
                request.longitude(), request.accuracyMeters(), request.deviceIdentifier(), null, request.deviceSequence(), request.utcOffsetMinutes(),
                request.faceProbeBase64());

        // 1. biometric profile APPROVED and active
        Optional<BiometricReviewStatus> reviewStatus = faceTemplateService.activeReviewStatus(employeeId);
        if (reviewStatus.isEmpty() || reviewStatus.get() != BiometricReviewStatus.APPROVED) {
            return ingestService.rejectPreGate(employeeId, submission, "BIOMETRIC_PROFILE_NOT_APPROVED", null);
        }

        // 2 + 4. current device APPROVED, active, and registered to this employee
        Optional<RegisteredDevice> deviceOpt = deviceRepository.findByEmployeeIdAndDeviceIdentifier(employeeId, request.deviceIdentifier());
        if (deviceOpt.isEmpty()) {
            return ingestService.rejectPreGate(employeeId, submission, "DEVICE_NOT_REGISTERED", null);
        }
        RegisteredDevice device = deviceOpt.get();
        if (device.getStatus() != DeviceApprovalStatus.APPROVED) {
            return ingestService.rejectPreGate(employeeId, submission, "DEVICE_NOT_APPROVED", device.getId());
        }
        if (!device.isMobile()) {
            return ingestService.rejectPreGate(employeeId, submission, "DEVICE_NOT_MOBILE", device.getId());
        }

        // 3. at least one approved active MOBILE device (naturally true given the two checks above - kept explicit per the acceptance spec)
        if (!deviceRepository.existsByEmployeeIdAndStatusAndMobileTrue(employeeId, DeviceApprovalStatus.APPROVED)) {
            return ingestService.rejectPreGate(employeeId, submission, "NO_APPROVED_MOBILE_DEVICE", device.getId());
        }

        // 5. one-time, short-lived challenge, valid and unused
        byte[] signature;
        try {
            signature = Base64.getDecoder().decode(request.challengeSignatureBase64());
        } catch (IllegalArgumentException e) {
            return ingestService.rejectPreGate(employeeId, submission, "CHALLENGE_SIGNATURE_INVALID", device.getId());
        }
        BiometricChallengeService.ConsumeOutcome consumeOutcome = challengeService.consume(employeeId, device.getId(), request.sessionRef(), signature);
        if (consumeOutcome != BiometricChallengeService.ConsumeOutcome.CONSUMED) {
            String code = switch (consumeOutcome) {
                case NOT_FOUND -> "CHALLENGE_NOT_FOUND";
                case EXPIRED -> "CHALLENGE_EXPIRED";
                case SIGNATURE_INVALID, CONSUMED -> "CHALLENGE_SIGNATURE_INVALID";
            };
            return ingestService.rejectPreGate(employeeId, submission, code, device.getId());
        }

        // 6. live face / PAD / deepfake-risk verification
        if (policy.biometricLivenessRequired()) {
            byte[] captureData = decodeOrEmpty(request.livenessCaptureBase64());
            List<java.time.Instant> frameTimestamps = request.frameTimestamps() == null ? List.of() : request.frameTimestamps();
            LivenessProvider.LivenessResult livenessResult = livenessProvider.assess(
                    new LivenessProvider.LivenessAssessmentRequest(employeeId, device.getId(), request.challengeType(), captureData, frameTimestamps));
            if (!livenessResult.passed()) {
                return ingestService.rejectPreGate(employeeId, submission, "LIVENESS_FAILED", device.getId());
            }
        }

        // 7. facial match
        FaceTemplateService.Verification verification = faceMatchProvider.match(employeeId, request.faceProbeBase64(), policy.faceThreshold());
        if (verification.result() != FaceTemplateService.Result.MATCHED) {
            String code = switch (verification.result()) {
                case MISMATCH -> "FACE_MISMATCH";
                case TEMPLATE_MISSING -> "FACE_TEMPLATE_MISSING";
                case PROBE_INVALID -> "FACE_PROBE_INVALID";
                case MATCHED -> "FACE_MISMATCH"; // unreachable - guarded by the enclosing if
            };
            return ingestService.rejectPreGate(employeeId, submission, code, device.getId());
        }

        // 8. mobile app / device integrity attestation
        if (policy.biometricAttestationRequired()) {
            AttestationProvider.AttestationResult attestationResult = attestationProvider.verify(new AttestationProvider.AttestationRequest(
                    employeeId, device.getId(), request.attestationPlatform(), request.attestationToken(), request.sessionRef().toString()));
            if (!attestationResult.passed()) {
                return ingestService.rejectPreGate(employeeId, submission, "ATTESTATION_FAILED", device.getId());
            }
        }

        // all 8 checks passed - the ONE punch pipeline takes it from here (idempotency, duplicate window, geofence/shift attribution, DailyAttendance sync).
        return submissionService.submit(employeeId, submission, false, policy);
    }

    private static byte[] decodeOrEmpty(String base64) {
        if (base64 == null || base64.isBlank()) {
            return new byte[0];
        }
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            return new byte[0];
        }
    }
}
