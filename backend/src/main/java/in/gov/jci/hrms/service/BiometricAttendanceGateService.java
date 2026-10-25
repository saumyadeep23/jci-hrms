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

import java.time.Instant;
import java.util.ArrayList;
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
    private final AttendanceAuditService auditService;

    public BiometricAttendanceGateService(FaceTemplateService faceTemplateService, RegisteredDeviceRepository deviceRepository,
                                           BiometricChallengeService challengeService, LivenessProvider livenessProvider, FaceMatchProvider faceMatchProvider,
                                           AttestationProvider attestationProvider, AttendancePolicyService policyService, PunchIngestService ingestService,
                                           PunchSubmissionService submissionService, AttendanceAuditService auditService) {
        this.faceTemplateService = faceTemplateService;
        this.deviceRepository = deviceRepository;
        this.challengeService = challengeService;
        this.livenessProvider = livenessProvider;
        this.faceMatchProvider = faceMatchProvider;
        this.attestationProvider = attestationProvider;
        this.policyService = policyService;
        this.ingestService = ingestService;
        this.submissionService = submissionService;
        this.auditService = auditService;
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
            List<Instant> frameTimestamps = request.frameTimestamps() == null ? List.of() : request.frameTimestamps();
            List<String> framesBase64 = request.livenessFramesBase64() == null ? List.of() : request.livenessFramesBase64();

            // Temporal challenge binding: every capture frame must have been taken no earlier than
            // the challenge's own TTL window before now, and not in the future - a burst captured
            // outside this window cannot be the one that was live-captured for THIS challenge, even
            // though it has no cryptographic signature of its own (the device credential only signs
            // the nonce, see BiometricChallengeService). This is a backend-only, best-effort binding;
            // it does not replace a future client-side signed-burst protocol.
            Instant now = Instant.now();
            Instant earliestAllowed = now.minusSeconds(policy.biometricChallengeTtlSeconds());
            boolean windowViolated = frameTimestamps.stream().anyMatch(ts -> ts.isBefore(earliestAllowed) || ts.isAfter(now.plusSeconds(5)));

            List<byte[]> frames = new ArrayList<>();
            boolean burstInvalid = framesBase64.size() < BiometricCaptureLimits.MIN_LIVENESS_FRAMES
                    || framesBase64.size() > BiometricCaptureLimits.MAX_LIVENESS_FRAMES
                    || framesBase64.size() != frameTimestamps.size();
            if (!burstInvalid) {
                for (String frameBase64 : framesBase64) {
                    byte[] decoded = BiometricCaptureLimits.decodeBoundedImage(frameBase64, BiometricCaptureLimits.MAX_FRAME_BYTES);
                    if (decoded == null) {
                        burstInvalid = true;
                        break;
                    }
                    frames.add(decoded);
                }
            }
            if (burstInvalid) {
                auditEvent("BIOMETRIC_LIVENESS_CHECK", employeeId, device.getId(), "LIVENESS_BURST_INVALID");
                return ingestService.rejectPreGate(employeeId, submission, "LIVENESS_BURST_INVALID", device.getId());
            }
            if (windowViolated) {
                auditEvent("BIOMETRIC_LIVENESS_CHECK", employeeId, device.getId(), "LIVENESS_CAPTURE_WINDOW_INVALID");
                return ingestService.rejectPreGate(employeeId, submission, "LIVENESS_CAPTURE_WINDOW_INVALID", device.getId());
            }

            LivenessProvider.LivenessResult livenessResult = livenessProvider.assess(
                    new LivenessProvider.LivenessAssessmentRequest(employeeId, device.getId(), request.challengeType(), request.sessionRef(), frames, frameTimestamps));
            auditEvent("BIOMETRIC_LIVENESS_CHECK", employeeId, device.getId(), livenessResult.passed() ? "PASSED" : livenessResult.reasonCode());
            if (!livenessResult.passed()) {
                // Distinguish "the vendor is unreachable/misconfigured" from an ordinary negative
                // liveness verdict - both LivenessProvider implementations shipped in this codebase
                // (UnavailableLivenessProvider, MinivisionLivenessProvider) use this exact reasonCode
                // for the former; anything else collapses to the generic client-facing denial.
                String code = "LIVENESS_PROVIDER_UNAVAILABLE".equals(livenessResult.reasonCode()) ? "LIVENESS_PROVIDER_UNAVAILABLE" : "LIVENESS_FAILED";
                return ingestService.rejectPreGate(employeeId, submission, code, device.getId());
            }
        }

        // 7. facial match - which probe field is read depends on the ACTIVE provider, never the request's own say-so.
        FaceMatchProvider.ProbeKind probeKind = faceMatchProvider.requiredProbeKind();
        String probe = probeKind == FaceMatchProvider.ProbeKind.RAW_IMAGE ? request.faceProbeImageBase64() : request.faceProbeBase64();
        if (probe == null || probe.isBlank()) {
            auditEvent("BIOMETRIC_FACE_MATCH_CHECK", employeeId, device.getId(), "FACE_PROBE_INVALID");
            return ingestService.rejectPreGate(employeeId, submission, "FACE_PROBE_INVALID", device.getId());
        }
        FaceTemplateService.Verification verification;
        try {
            verification = faceMatchProvider.match(employeeId, probe, policy.faceThreshold());
        } catch (FaceMatchProviderUnavailableException e) {
            auditEvent("BIOMETRIC_FACE_MATCH_CHECK", employeeId, device.getId(), "FACE_MATCH_PROVIDER_UNAVAILABLE");
            return ingestService.rejectPreGate(employeeId, submission, "FACE_MATCH_PROVIDER_UNAVAILABLE", device.getId());
        }
        auditEvent("BIOMETRIC_FACE_MATCH_CHECK", employeeId, device.getId(), verification.result().name());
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
            auditEvent("BIOMETRIC_ATTESTATION_CHECK", employeeId, device.getId(), attestationResult.passed() ? "PASSED" : attestationResult.reasonCode());
            if (!attestationResult.passed()) {
                return ingestService.rejectPreGate(employeeId, submission, "ATTESTATION_FAILED", device.getId());
            }
        }

        // all 8 checks passed - the ONE punch pipeline takes it from here (idempotency, duplicate window, geofence/shift attribution, DailyAttendance sync).
        // PunchIngestService.ingest() independently re-verifies submission.faceProbe() (the EMBEDDING
        // field) against policy.faceRequired() - harmless redundancy when the embedding provider is
        // active (same field this gate already matched on), but when CompreFace/RAW_IMAGE mode is
        // active there IS no embedding to hand it (faceProbeBase64 may be null), and this gate has
        // already authoritatively matched the raw-image probe above. Force faceRequired=false on
        // JUST this call so the general pipeline's embedding recheck cannot re-reject what this gate
        // already accepted - the MobilePunch row's verificationResult then reads NOT_PERFORMED for a
        // CompreFace-gated punch (the authoritative verdict lives in the BIOMETRIC_FACE_MATCH_CHECK
        // audit event instead), a known, documented difference from the embedding-provider path.
        AttendancePolicyService.Policy effectivePolicy = probeKind == FaceMatchProvider.ProbeKind.RAW_IMAGE
                ? new AttendancePolicyService.Policy(false, policy.faceThreshold(), policy.deviceBindingRequired(), policy.clockSkewFlagSeconds(),
                        policy.futureRejectSeconds(), policy.duplicateWindowSeconds(), policy.shiftMarginMinutes(), policy.identityCacheTtlHours(),
                        policy.maxBatchSize(), policy.biometricChallengeTtlSeconds(), policy.biometricChallengeRateLimitPerMinute(),
                        policy.biometricLivenessRequired(), policy.biometricAttestationRequired())
                : policy;
        return submissionService.submit(employeeId, submission, false, effectivePolicy);
    }

    /** Traceability for every vendor-seam decision - employee/device/outcome only, NEVER the capture bytes themselves. */
    private void auditEvent(String eventType, Long employeeId, Long deviceId, String outcomeCode) {
        auditService.record(eventType, null, employeeId, null, "REGISTERED_DEVICE", String.valueOf(deviceId), outcomeCode, null);
    }
}
