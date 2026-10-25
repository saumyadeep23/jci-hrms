package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BiometricPunchVerifyRequest;
import in.gov.jci.hrms.dto.DeviceRegistrationRequest;
import in.gov.jci.hrms.dto.DeviceStatusUpdateRequest;
import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.DeviceType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.PunchType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.sql.Date;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The 8-point biometric attendance gate wired to REAL crypto (DeviceCredentialService),
 * REAL DB-backed challenge single-use (BiometricChallengeService), and the REAL punch pipeline on
 * success - BiometricAttendanceGateServiceTest covers the orchestration logic itself with mocks;
 * this proves the pieces actually fit together. Liveness/attestation use the test-only controllable
 * doubles (TestLivenessProvider/TestAttestationProvider), never the production fail-closed stubs.
 */
@SpringBootTest
class BiometricAttendanceGateIT extends LeavePolicyFixture {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired BiometricAttendanceGateService gate;
    @Autowired BiometricChallengeService challengeService;
    @Autowired AttendanceIdentityService identity;
    @Autowired BiometricReviewService review;
    @Autowired DeviceRegistrationService deviceRegistrationService;
    @Autowired RegisteredDeviceService registeredDeviceService;
    @Autowired in.gov.jci.hrms.repository.RegisteredDeviceRepository devices;
    @Autowired TestLivenessProvider testLiveness;
    @Autowired TestAttestationProvider testAttestation;

    private static String template(long seed) {
        Random r = new Random(seed);
        float[] v = new float[128];
        for (int i = 0; i < v.length; i++) v[i] = r.nextFloat() - 0.5f;
        return FaceTemplateService.encode(v);
    }

    /** Registers + approves a mobile device with a real EC keypair, returning the device id and the signing key. */
    private record ReadyDevice(Long id, java.security.PrivateKey privateKey) {
    }

    private ReadyDevice readyMobileDevice(Employee employee, String identifier) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keyPair = generator.generateKeyPair();
        String publicKeyBase64 = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());

        var registered = deviceRegistrationService.register(employee.getId(),
                new DeviceRegistrationRequest("Phone", DeviceType.ANDROID_MOBILE, identifier, "Android", null, publicKeyBase64, "EC_P256"));
        registeredDeviceService.updateStatus(registered.id(), new DeviceStatusUpdateRequest(DeviceApprovalStatus.APPROVED, null), approver.getId());
        return new ReadyDevice(registered.id(), keyPair.getPrivate());
    }

    private String signNonce(java.security.PrivateKey privateKey, String nonceBase64) throws Exception {
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(Base64.getDecoder().decode(nonceBase64));
        return Base64.getEncoder().encodeToString(signer.sign());
    }

    private static final byte[] JPEG_FRAME = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3};

    private BiometricPunchVerifyRequest verifyRequest(UUID sessionRef, String deviceIdentifier, String signatureBase64, String faceProbe, Instant punchTime) {
        return new BiometricPunchVerifyRequest(sessionRef, PunchType.IN, deviceIdentifier, UUID.randomUUID(), punchTime, new BigDecimal("28.6139"),
                new BigDecimal("77.2090"), new BigDecimal("5"), 330, 1L, signatureBase64, "BLINK",
                List.of(Base64.getEncoder().encodeToString(JPEG_FRAME)), List.of(Instant.now()), faceProbe, null,
                AttestationProvider.Platform.ANDROID_PLAY_INTEGRITY, "attestation-token");
    }

    @Test void fullHappyPath_allEightChecksPass_createsRealAttendance() throws Exception {
        Employee e = regular("BAG1", Gender.MALE);
        ReadyDevice device = readyMobileDevice(e, "bag-dev-" + seq);
        String tpl = template(1);
        identity.enrolOwn(e.getId(), tpl, "model-x");
        review.approve(e.getId(), approver.getId());
        testLiveness.forcePass(e.getId());
        testAttestation.forcePass(e.getId());

        UUID sessionRef = UUID.randomUUID();
        var challenge = challengeService.issue(e, devices.findById(device.id()).orElseThrow(), sessionRef, PunchType.IN, in.gov.jci.hrms.entity.ChallengeType.BLINK);
        String signature = signNonce(device.privateKey(), challenge.nonce());
        Instant punchTime = Instant.now().atZone(IST).toInstant();

        PunchOutcome outcome = gate.evaluate(e.getId(), verifyRequest(sessionRef, "bag-dev-" + seq, signature, tpl, punchTime));

        assertThat(outcome.status()).isEqualTo(PunchOutcome.Status.ACCEPTED);
        assertThat(outcome.punch().getVerificationResult()).isEqualTo("MATCHED");
        assertThat(count("select count(*) from daily_attendance where employee_id = ? and attendance_date = ?", e.getId(),
                Date.valueOf(punchTime.atZone(IST).toLocalDate()))).isEqualTo(1);
    }

    @Test void replayingAConsumedChallenge_isDenied_andNeverCreatesASecondAttendanceRow() throws Exception {
        Employee e = regular("BAG2", Gender.FEMALE);
        ReadyDevice device = readyMobileDevice(e, "bag-dev-" + seq);
        String tpl = template(2);
        identity.enrolOwn(e.getId(), tpl, "model-x");
        review.approve(e.getId(), approver.getId());
        testLiveness.forcePass(e.getId());
        testAttestation.forcePass(e.getId());

        UUID sessionRef = UUID.randomUUID();
        var challenge = challengeService.issue(e, devices.findById(device.id()).orElseThrow(), sessionRef, PunchType.IN, in.gov.jci.hrms.entity.ChallengeType.BLINK);
        String signature = signNonce(device.privateKey(), challenge.nonce());
        Instant punchTime = Instant.now().atZone(IST).toInstant();

        PunchOutcome first = gate.evaluate(e.getId(), verifyRequest(sessionRef, "bag-dev-" + seq, signature, tpl, punchTime));
        assertThat(first.status()).isEqualTo(PunchOutcome.Status.ACCEPTED);

        PunchOutcome replay = gate.evaluate(e.getId(), verifyRequest(sessionRef, "bag-dev-" + seq, signature, tpl, punchTime.plusSeconds(5)));

        assertThat(replay.status()).isEqualTo(PunchOutcome.Status.REJECTED);
        assertThat(replay.code()).isEqualTo("CHALLENGE_NOT_FOUND");
        assertThat(count("select count(*) from mobile_punches where id = ?", replay.punch().getId())).isEqualTo(1);
        assertThat(count("select count(*) from daily_attendance where employee_id = ?", e.getId())).isEqualTo(1);
    }

    @Test void deniedBiometricAttempt_isLoggedAsEvidence_withoutEverCallingAttendanceAggregation() throws Exception {
        Employee e = regular("BAG3", Gender.MALE);
        ReadyDevice device = readyMobileDevice(e, "bag-dev-" + seq);
        // deliberately NOT approving the biometric enrolment
        identity.enrolOwn(e.getId(), template(3), "model-x");
        testLiveness.forcePass(e.getId());
        testAttestation.forcePass(e.getId());

        UUID sessionRef = UUID.randomUUID();
        var challenge = challengeService.issue(e, devices.findById(device.id()).orElseThrow(), sessionRef, PunchType.IN, in.gov.jci.hrms.entity.ChallengeType.BLINK);
        String signature = signNonce(device.privateKey(), challenge.nonce());
        Instant punchTime = Instant.now().atZone(IST).toInstant();

        PunchOutcome outcome = gate.evaluate(e.getId(), verifyRequest(sessionRef, "bag-dev-" + seq, signature, template(3), punchTime));

        assertThat(outcome.status()).isEqualTo(PunchOutcome.Status.REJECTED);
        assertThat(outcome.code()).isEqualTo("BIOMETRIC_PROFILE_NOT_APPROVED");
        assertThat(jdbc.queryForObject("select review_status from mobile_punches where id = ?", String.class, outcome.punch().getId())).isEqualTo("REJECTED");
        assertThat(count("select count(*) from daily_attendance where employee_id = ?", e.getId())).isZero();
    }
}
