package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AttendanceBiometricChallenge;
import in.gov.jci.hrms.entity.ChallengeStatus;
import in.gov.jci.hrms.entity.ChallengeType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.RegisteredDevice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.AttendanceBiometricChallengeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Gate check #5: issues a one-time, short-lived challenge bound to (employee, device, session,
 * punch type), rate-limited per (employee, device), and consumes it exactly once on a verified
 * device signature (DeviceCredentialService). A CONSUMED challenge is immutable at the DB level
 * (V239) - reuse/replay always fails closed, never silently re-validates.
 */
@Service
@Transactional(readOnly = true)
public class BiometricChallengeService {

    public record IssuedChallenge(Long challengeId, String nonce, ChallengeType challengeType, Instant expiresAt) {
    }

    private final AttendanceBiometricChallengeRepository repository;
    private final AttendancePolicyService policyService;
    private final DeviceCredentialService credentialService;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Clock clock;

    @Autowired
    public BiometricChallengeService(AttendanceBiometricChallengeRepository repository, AttendancePolicyService policyService,
                                      DeviceCredentialService credentialService) {
        this(repository, policyService, credentialService, Clock.systemUTC());
    }

    BiometricChallengeService(AttendanceBiometricChallengeRepository repository, AttendancePolicyService policyService,
                               DeviceCredentialService credentialService, Clock clock) {
        this.repository = repository;
        this.policyService = policyService;
        this.credentialService = credentialService;
        this.clock = clock;
    }

    @Transactional
    public IssuedChallenge issue(Employee employee, RegisteredDevice device, UUID sessionRef, PunchType punchType, ChallengeType challengeType) {
        Instant now = clock.instant();
        AttendancePolicyService.Policy policy = policyService.current();

        Optional<AttendanceBiometricChallenge> existing = repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(
                employee.getId(), device.getId(), sessionRef, ChallengeStatus.ISSUED);
        if (existing.isPresent()) {
            AttendanceBiometricChallenge challenge = existing.get();
            if (!challenge.isExpired(now)) {
                return new IssuedChallenge(challenge.getId(), challenge.getChallengeNonce(), challenge.getChallengeType(), challenge.getExpiresAt());
            }
            challenge.expire();
            repository.saveAndFlush(challenge);
        }

        long recent = repository.countByEmployeeIdAndRegisteredDeviceIdAndIssuedAtAfter(employee.getId(), device.getId(), now.minusSeconds(60));
        if (recent >= policy.biometricChallengeRateLimitPerMinute()) {
            throw new BusinessRuleViolationException("BIOMETRIC_CHALLENGE_RATE_LIMITED: too many challenge requests for this device - try again shortly");
        }

        byte[] nonceBytes = new byte[32];
        secureRandom.nextBytes(nonceBytes);
        String nonce = Base64.getEncoder().encodeToString(nonceBytes);
        Instant expiresAt = now.plusSeconds(policy.biometricChallengeTtlSeconds());
        AttendanceBiometricChallenge challenge = repository.saveAndFlush(
                new AttendanceBiometricChallenge(employee, device, sessionRef, punchType, challengeType, nonce, expiresAt));
        return new IssuedChallenge(challenge.getId(), nonce, challengeType, challenge.getExpiresAt());
    }

    public enum ConsumeOutcome { CONSUMED, NOT_FOUND, EXPIRED, SIGNATURE_INVALID }

    /**
     * Verifies the device's signature over the challenge nonce and, only on success, atomically
     * flips the challenge to CONSUMED (single-use from here on, enforced by the DB trigger too).
     * {@code signature} is raw signature bytes, base64-decoded by the caller.
     */
    @Transactional
    public ConsumeOutcome consume(Long employeeId, Long registeredDeviceId, UUID sessionRef, byte[] signature) {
        Optional<AttendanceBiometricChallenge> found = repository.findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(
                employeeId, registeredDeviceId, sessionRef, ChallengeStatus.ISSUED);
        if (found.isEmpty()) {
            return ConsumeOutcome.NOT_FOUND;
        }
        AttendanceBiometricChallenge challenge = found.get();
        Instant now = clock.instant();
        if (challenge.isExpired(now)) {
            challenge.expire();
            repository.saveAndFlush(challenge);
            return ConsumeOutcome.EXPIRED;
        }
        byte[] nonceBytes = Base64.getDecoder().decode(challenge.getChallengeNonce());
        boolean verified = credentialService.verifySignature(challenge.getRegisteredDevice(), nonceBytes, signature);
        if (!verified) {
            challenge.fail();
            repository.saveAndFlush(challenge);
            return ConsumeOutcome.SIGNATURE_INVALID;
        }
        challenge.consume(now);
        repository.saveAndFlush(challenge);
        return ConsumeOutcome.CONSUMED;
    }
}
