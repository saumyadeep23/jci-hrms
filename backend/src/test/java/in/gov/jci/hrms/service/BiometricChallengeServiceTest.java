package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AttendanceBiometricChallenge;
import in.gov.jci.hrms.entity.ChallengeStatus;
import in.gov.jci.hrms.entity.ChallengeType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.DeviceType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.AttendanceBiometricChallengeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BiometricChallengeServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T09:00:00Z");

    @Mock
    private AttendanceBiometricChallengeRepository repository;
    @Mock
    private AttendancePolicyService policyService;
    @Mock
    private DeviceCredentialService credentialService;

    private BiometricChallengeService service;
    private Employee employee;
    private RegisteredDevice device;
    private UUID sessionRef;

    @BeforeEach
    void setUp() {
        service = new BiometricChallengeService(repository, policyService, credentialService, Clock.fixed(NOW, ZoneOffset.UTC));

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Field Officer");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com", LocalDate.of(2024, 1, 15), department, designation);
        ReflectionTestUtils.setField(employee, "id", 1L);
        device = new RegisteredDevice(employee, "Phone", DeviceType.ANDROID_MOBILE, "device-1", "Android");
        ReflectionTestUtils.setField(device, "id", 10L);
        sessionRef = UUID.randomUUID();
    }

    private void stubPolicy() {
        when(policyService.current()).thenReturn(new AttendancePolicyService.Policy(
                false, new BigDecimal("0.85"), false, 300, 3600, 60, 240, 72, 200, 60, 10, true, true));
    }

    @Test
    void issue_whenNoExistingChallenge_createsOneWithPolicyTtl() {
        stubPolicy();
        when(repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(1L, 10L, sessionRef, ChallengeStatus.ISSUED)).thenReturn(Optional.empty());
        when(repository.countByEmployeeIdAndRegisteredDeviceIdAndIssuedAtAfter(1L, 10L, NOW.minusSeconds(60))).thenReturn(0L);
        when(repository.saveAndFlush(any(AttendanceBiometricChallenge.class))).thenAnswer(inv -> {
            AttendanceBiometricChallenge c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", 99L);
            return c;
        });

        var issued = service.issue(employee, device, sessionRef, PunchType.IN, ChallengeType.BLINK);

        assertThat(issued.challengeId()).isEqualTo(99L);
        assertThat(issued.expiresAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(issued.nonce()).isNotBlank();
    }

    @Test
    void issue_whenAnUnexpiredChallengeAlreadyExistsForTheSameSession_returnsItUnchanged() {
        AttendanceBiometricChallenge existing = new AttendanceBiometricChallenge(employee, device, sessionRef, PunchType.IN, ChallengeType.BLINK, "existing-nonce", NOW.plusSeconds(30));
        ReflectionTestUtils.setField(existing, "id", 5L);
        when(repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(1L, 10L, sessionRef, ChallengeStatus.ISSUED)).thenReturn(Optional.of(existing));

        var issued = service.issue(employee, device, sessionRef, PunchType.IN, ChallengeType.BLINK);

        assertThat(issued.challengeId()).isEqualTo(5L);
        assertThat(issued.nonce()).isEqualTo("existing-nonce");
    }

    @Test
    void issue_whenRateLimitExceeded_throws() {
        stubPolicy();
        when(repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(1L, 10L, sessionRef, ChallengeStatus.ISSUED)).thenReturn(Optional.empty());
        when(repository.countByEmployeeIdAndRegisteredDeviceIdAndIssuedAtAfter(1L, 10L, NOW.minusSeconds(60))).thenReturn(10L);

        assertThatThrownBy(() -> service.issue(employee, device, sessionRef, PunchType.IN, ChallengeType.BLINK))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_CHALLENGE_RATE_LIMITED");
    }

    @Test
    void consume_withValidSignature_marksConsumed() {
        AttendanceBiometricChallenge challenge = new AttendanceBiometricChallenge(employee, device, sessionRef, PunchType.IN, ChallengeType.BLINK,
                java.util.Base64.getEncoder().encodeToString("nonce-bytes".getBytes()), NOW.plusSeconds(30));
        when(repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(1L, 10L, sessionRef, ChallengeStatus.ISSUED)).thenReturn(Optional.of(challenge));
        when(credentialService.verifySignature(device, "nonce-bytes".getBytes(), new byte[]{1, 2, 3})).thenReturn(true);

        var outcome = service.consume(1L, 10L, sessionRef, new byte[]{1, 2, 3});

        assertThat(outcome).isEqualTo(BiometricChallengeService.ConsumeOutcome.CONSUMED);
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.CONSUMED);
    }

    @Test
    void consume_withInvalidSignature_marksFailed_notConsumed() {
        AttendanceBiometricChallenge challenge = new AttendanceBiometricChallenge(employee, device, sessionRef, PunchType.IN, ChallengeType.BLINK,
                java.util.Base64.getEncoder().encodeToString("nonce-bytes".getBytes()), NOW.plusSeconds(30));
        when(repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(1L, 10L, sessionRef, ChallengeStatus.ISSUED)).thenReturn(Optional.of(challenge));
        when(credentialService.verifySignature(any(), any(), any())).thenReturn(false);

        var outcome = service.consume(1L, 10L, sessionRef, new byte[]{9, 9, 9});

        assertThat(outcome).isEqualTo(BiometricChallengeService.ConsumeOutcome.SIGNATURE_INVALID);
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.FAILED);
    }

    @Test
    void consume_whenNoIssuedChallengeExists_returnsNotFound() {
        when(repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(1L, 10L, sessionRef, ChallengeStatus.ISSUED)).thenReturn(Optional.empty());

        assertThat(service.consume(1L, 10L, sessionRef, new byte[]{1})).isEqualTo(BiometricChallengeService.ConsumeOutcome.NOT_FOUND);
    }

    @Test
    void consume_whenChallengeExpired_marksExpired_neverCallsSignatureVerification() {
        AttendanceBiometricChallenge challenge = new AttendanceBiometricChallenge(employee, device, sessionRef, PunchType.IN, ChallengeType.BLINK,
                "nonce", NOW.minusSeconds(1));
        when(repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(1L, 10L, sessionRef, ChallengeStatus.ISSUED)).thenReturn(Optional.of(challenge));

        var outcome = service.consume(1L, 10L, sessionRef, new byte[]{1});

        assertThat(outcome).isEqualTo(BiometricChallengeService.ConsumeOutcome.EXPIRED);
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.EXPIRED);
    }
}
