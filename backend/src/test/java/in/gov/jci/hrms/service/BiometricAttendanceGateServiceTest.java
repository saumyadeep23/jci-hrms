package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BiometricPunchVerifyRequest;
import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.entity.BiometricReviewStatus;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.DeviceType;
import in.gov.jci.hrms.entity.MobilePunch;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import in.gov.jci.hrms.service.AttestationProvider.Platform;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure orchestration coverage of the 8-point gate, with every dependency mocked so each check can
 * be exercised independently of what's reachable through real data (e.g. check #3 is naturally
 * redundant with check #2 given the current implementation always requires the punching device
 * itself to be mobile - this test still proves the guard exists and fires correctly on its own).
 * BiometricAttendanceGateServiceIT covers the same gate wired to real crypto/DB/policy.
 */
@ExtendWith(MockitoExtension.class)
class BiometricAttendanceGateServiceTest {

    private static final Long EMPLOYEE_ID = 1L;
    private static final Long DEVICE_ID = 10L;

    @Mock private FaceTemplateService faceTemplateService;
    @Mock private RegisteredDeviceRepository deviceRepository;
    @Mock private BiometricChallengeService challengeService;
    @Mock private LivenessProvider livenessProvider;
    @Mock private FaceMatchProvider faceMatchProvider;
    @Mock private AttestationProvider attestationProvider;
    @Mock private AttendancePolicyService policyService;
    @Mock private PunchIngestService ingestService;
    @Mock private PunchSubmissionService submissionService;
    @Mock private AttendanceAuditService auditService;

    private BiometricAttendanceGateService gate;
    private RegisteredDevice mobileDevice;
    private UUID sessionRef;

    private static final byte[] JPEG_FRAME = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3};

    @BeforeEach
    void setUp() {
        gate = new BiometricAttendanceGateService(faceTemplateService, deviceRepository, challengeService, livenessProvider, faceMatchProvider,
                attestationProvider, policyService, ingestService, submissionService, auditService);

        mobileDevice = mock(RegisteredDevice.class);
        org.mockito.Mockito.lenient().when(mobileDevice.getId()).thenReturn(DEVICE_ID);
        org.mockito.Mockito.lenient().when(mobileDevice.getStatus()).thenReturn(DeviceApprovalStatus.APPROVED);
        org.mockito.Mockito.lenient().when(mobileDevice.isMobile()).thenReturn(true);
        org.mockito.Mockito.lenient().when(faceMatchProvider.requiredProbeKind()).thenReturn(FaceMatchProvider.ProbeKind.EMBEDDING);
        sessionRef = UUID.randomUUID();

        when(policyService.current()).thenReturn(new AttendancePolicyService.Policy(
                false, new BigDecimal("0.85"), false, 300, 3600, 60, 240, 72, 200, 60, 10, true, true));
    }

    private BiometricPunchVerifyRequest request() {
        return new BiometricPunchVerifyRequest(sessionRef, PunchType.IN, "dev-1", UUID.randomUUID(), Instant.now(), new BigDecimal("28.6"),
                new BigDecimal("77.2"), new BigDecimal("5"), 330, 1L, Base64.getEncoder().encodeToString(new byte[]{1, 2, 3}), "BLINK",
                List.of(Base64.getEncoder().encodeToString(JPEG_FRAME)), List.of(Instant.now()), "probe-base64", null,
                Platform.ANDROID_PLAY_INTEGRITY, "attestation-token");
    }

    private void stubAllChecksUpToButNotIncluding(int failingCheck) {
        if (failingCheck > 1) when(faceTemplateService.activeReviewStatus(EMPLOYEE_ID)).thenReturn(Optional.of(BiometricReviewStatus.APPROVED));
        if (failingCheck > 2) when(deviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "dev-1")).thenReturn(Optional.of(mobileDevice));
        if (failingCheck > 3) when(deviceRepository.existsByEmployeeIdAndStatusAndMobileTrue(EMPLOYEE_ID, DeviceApprovalStatus.APPROVED)).thenReturn(true);
        if (failingCheck > 5) when(challengeService.consume(eq(EMPLOYEE_ID), eq(DEVICE_ID), eq(sessionRef), any())).thenReturn(BiometricChallengeService.ConsumeOutcome.CONSUMED);
        if (failingCheck > 6) when(livenessProvider.assess(any())).thenReturn(new LivenessProvider.LivenessResult(true, null));
        if (failingCheck > 7) when(faceMatchProvider.match(eq(EMPLOYEE_ID), any(), any())).thenReturn(new FaceTemplateService.Verification(FaceTemplateService.Result.MATCHED, new BigDecimal("0.99")));
    }

    private PunchOutcome rejectedOutcome(String code) {
        MobilePunch evidence = mock(MobilePunch.class);
        when(ingestService.rejectPreGate(eq(EMPLOYEE_ID), any(), eq(code), any())).thenReturn(PunchOutcome.rejected(evidence, code));
        return PunchOutcome.rejected(evidence, code);
    }

    @Test
    void check1_biometricProfileNotApproved_denies() {
        when(faceTemplateService.activeReviewStatus(EMPLOYEE_ID)).thenReturn(Optional.of(BiometricReviewStatus.PENDING_REVIEW));
        rejectedOutcome("BIOMETRIC_PROFILE_NOT_APPROVED");

        PunchOutcome outcome = gate.evaluate(EMPLOYEE_ID, request());

        assertThat(outcome.code()).isEqualTo("BIOMETRIC_PROFILE_NOT_APPROVED");
        verify(submissionService, never()).submit(any(), any(), anyBoolean(), any());
    }

    @Test
    void check1_noEnrolmentAtAll_denies() {
        when(faceTemplateService.activeReviewStatus(EMPLOYEE_ID)).thenReturn(Optional.empty());
        rejectedOutcome("BIOMETRIC_PROFILE_NOT_APPROVED");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("BIOMETRIC_PROFILE_NOT_APPROVED");
    }

    @Test
    void check2and4_deviceNotRegisteredToEmployee_denies() {
        stubAllChecksUpToButNotIncluding(2);
        when(deviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "dev-1")).thenReturn(Optional.empty());
        rejectedOutcome("DEVICE_NOT_REGISTERED");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("DEVICE_NOT_REGISTERED");
    }

    @Test
    void check2_deviceNotApproved_denies() {
        stubAllChecksUpToButNotIncluding(2);
        when(mobileDevice.getStatus()).thenReturn(DeviceApprovalStatus.SUSPENDED);
        when(deviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "dev-1")).thenReturn(Optional.of(mobileDevice));
        rejectedOutcome("DEVICE_NOT_APPROVED");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("DEVICE_NOT_APPROVED");
    }

    @Test
    void check2_deviceNotMobile_denies() {
        stubAllChecksUpToButNotIncluding(2);
        when(mobileDevice.isMobile()).thenReturn(false);
        when(deviceRepository.findByEmployeeIdAndDeviceIdentifier(EMPLOYEE_ID, "dev-1")).thenReturn(Optional.of(mobileDevice));
        rejectedOutcome("DEVICE_NOT_MOBILE");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("DEVICE_NOT_MOBILE");
    }

    @Test
    void check3_noApprovedMobileDeviceAtAll_denies_evenThoughCurrentDeviceIsMobile() {
        stubAllChecksUpToButNotIncluding(3);
        when(deviceRepository.existsByEmployeeIdAndStatusAndMobileTrue(EMPLOYEE_ID, DeviceApprovalStatus.APPROVED)).thenReturn(false);
        rejectedOutcome("NO_APPROVED_MOBILE_DEVICE");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("NO_APPROVED_MOBILE_DEVICE");
    }

    @Test
    void check5_challengeExpired_denies() {
        stubAllChecksUpToButNotIncluding(5);
        when(challengeService.consume(eq(EMPLOYEE_ID), eq(DEVICE_ID), eq(sessionRef), any())).thenReturn(BiometricChallengeService.ConsumeOutcome.EXPIRED);
        rejectedOutcome("CHALLENGE_EXPIRED");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("CHALLENGE_EXPIRED");
    }

    @Test
    void check5_challengeSignatureInvalid_denies() {
        stubAllChecksUpToButNotIncluding(5);
        when(challengeService.consume(eq(EMPLOYEE_ID), eq(DEVICE_ID), eq(sessionRef), any())).thenReturn(BiometricChallengeService.ConsumeOutcome.SIGNATURE_INVALID);
        rejectedOutcome("CHALLENGE_SIGNATURE_INVALID");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("CHALLENGE_SIGNATURE_INVALID");
    }

    @Test
    void check6_livenessFailed_denies_neverReachesFaceMatchOrAttestation() {
        stubAllChecksUpToButNotIncluding(6);
        when(livenessProvider.assess(any())).thenReturn(LivenessProvider.LivenessResult.deny("NOT_LIVE"));
        rejectedOutcome("LIVENESS_FAILED");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("LIVENESS_FAILED");
        verify(faceMatchProvider, never()).match(any(), any(), any());
        verify(attestationProvider, never()).verify(any());
    }

    @Test
    void check6_livenessBurstInvalid_wrongMediaType_denies_withoutCallingLivenessProvider() {
        stubAllChecksUpToButNotIncluding(6);
        BiometricPunchVerifyRequest badBurst = new BiometricPunchVerifyRequest(sessionRef, PunchType.IN, "dev-1", UUID.randomUUID(), Instant.now(),
                new BigDecimal("28.6"), new BigDecimal("77.2"), new BigDecimal("5"), 330, 1L, Base64.getEncoder().encodeToString(new byte[]{1, 2, 3}),
                "BLINK", List.of(Base64.getEncoder().encodeToString("not-an-image".getBytes())), List.of(Instant.now()), "probe-base64", null,
                Platform.ANDROID_PLAY_INTEGRITY, "attestation-token");
        rejectedOutcome("LIVENESS_BURST_INVALID");

        assertThat(gate.evaluate(EMPLOYEE_ID, badBurst).code()).isEqualTo("LIVENESS_BURST_INVALID");
        verify(livenessProvider, never()).assess(any());
    }

    @Test
    void check6_livenessCaptureWindowStale_denies() {
        stubAllChecksUpToButNotIncluding(6);
        BiometricPunchVerifyRequest staleCapture = new BiometricPunchVerifyRequest(sessionRef, PunchType.IN, "dev-1", UUID.randomUUID(), Instant.now(),
                new BigDecimal("28.6"), new BigDecimal("77.2"), new BigDecimal("5"), 330, 1L, Base64.getEncoder().encodeToString(new byte[]{1, 2, 3}),
                "BLINK", List.of(Base64.getEncoder().encodeToString(JPEG_FRAME)), List.of(Instant.now().minusSeconds(3600)), "probe-base64", null,
                Platform.ANDROID_PLAY_INTEGRITY, "attestation-token");
        rejectedOutcome("LIVENESS_CAPTURE_WINDOW_INVALID");

        assertThat(gate.evaluate(EMPLOYEE_ID, staleCapture).code()).isEqualTo("LIVENESS_CAPTURE_WINDOW_INVALID");
        verify(livenessProvider, never()).assess(any());
    }

    @Test
    void check7_faceMatchProviderUnavailable_denies_asDistinctCodeFromMismatch() {
        stubAllChecksUpToButNotIncluding(7);
        when(faceMatchProvider.match(eq(EMPLOYEE_ID), any(), any())).thenThrow(new FaceMatchProviderUnavailableException("vendor down"));
        rejectedOutcome("FACE_MATCH_PROVIDER_UNAVAILABLE");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("FACE_MATCH_PROVIDER_UNAVAILABLE");
    }

    @Test
    void check7_rawImageProviderActive_missingProbeImage_denies_withoutCallingMatch() {
        stubAllChecksUpToButNotIncluding(7);
        when(faceMatchProvider.requiredProbeKind()).thenReturn(FaceMatchProvider.ProbeKind.RAW_IMAGE);
        rejectedOutcome("FACE_PROBE_INVALID");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("FACE_PROBE_INVALID");
        verify(faceMatchProvider, never()).match(any(), any(), any());
    }

    @Test
    void check7_faceMismatch_denies() {
        stubAllChecksUpToButNotIncluding(7);
        when(faceMatchProvider.match(eq(EMPLOYEE_ID), any(), any())).thenReturn(new FaceTemplateService.Verification(FaceTemplateService.Result.MISMATCH, new BigDecimal("0.10")));
        rejectedOutcome("FACE_MISMATCH");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("FACE_MISMATCH");
    }

    @Test
    void check8_attestationFailed_denies_afterFaceMatchedSuccessfully() {
        stubAllChecksUpToButNotIncluding(8);
        when(attestationProvider.verify(any())).thenReturn(AttestationProvider.AttestationResult.deny("ROOTED_DEVICE"));
        rejectedOutcome("ATTESTATION_FAILED");

        assertThat(gate.evaluate(EMPLOYEE_ID, request()).code()).isEqualTo("ATTESTATION_FAILED");
        verify(submissionService, never()).submit(any(), any(), eq(false), any());
    }

    @Test
    void allEightChecksPass_delegatesToTheOnePunchPipeline_andNeverCallsRejectPreGate() {
        stubAllChecksUpToButNotIncluding(9);
        when(attestationProvider.verify(any())).thenReturn(new AttestationProvider.AttestationResult(true, null));
        MobilePunch accepted = mock(MobilePunch.class);
        when(submissionService.submit(eq(EMPLOYEE_ID), any(), eq(false), any())).thenReturn(PunchOutcome.accepted(accepted));

        PunchOutcome outcome = gate.evaluate(EMPLOYEE_ID, request());

        assertThat(outcome.status()).isEqualTo(PunchOutcome.Status.ACCEPTED);
        verify(ingestService, never()).rejectPreGate(any(), any(), any(), any());

        ArgumentCaptor<Boolean> offlineCaptor = ArgumentCaptor.forClass(Boolean.class);
        verify(submissionService).submit(eq(EMPLOYEE_ID), any(), offlineCaptor.capture(), any());
        assertThat(offlineCaptor.getValue()).isFalse();
    }
}
