package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Gate check #5's one-time, short-lived challenge, bound to (employee, device, session, punch
 * type). Issued, then either CONSUMED exactly once (a verified device signature over
 * {@code challengeNonce}, see DeviceCredentialService/BiometricChallengeService), or EXPIRED/
 * FAILED. CONSUMED is terminal - a DB trigger (V239) blocks any further mutation, so a verified
 * challenge can never be replayed or quietly repurposed.
 */
@Entity
@Table(name = "attendance_biometric_challenges")
public class AttendanceBiometricChallenge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registered_device_id", nullable = false)
    private RegisteredDevice registeredDevice;

    @Column(name = "session_ref", nullable = false)
    private UUID sessionRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "punch_type", nullable = false, length = 3)
    private PunchType punchType;

    @Enumerated(EnumType.STRING)
    @Column(name = "challenge_type", nullable = false, length = 30)
    private ChallengeType challengeType;

    @Column(name = "challenge_nonce", nullable = false, length = 255)
    private String challengeNonce;

    @CreationTimestamp
    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private ChallengeStatus status = ChallengeStatus.ISSUED;

    protected AttendanceBiometricChallenge() {
    }

    public AttendanceBiometricChallenge(Employee employee, RegisteredDevice registeredDevice, UUID sessionRef, PunchType punchType,
                                         ChallengeType challengeType, String challengeNonce, Instant expiresAt) {
        this.employee = employee;
        this.registeredDevice = registeredDevice;
        this.sessionRef = sessionRef;
        this.punchType = punchType;
        this.challengeType = challengeType;
        this.challengeNonce = challengeNonce;
        this.expiresAt = expiresAt;
    }

    public Long getId() {
        return id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public RegisteredDevice getRegisteredDevice() {
        return registeredDevice;
    }

    public UUID getSessionRef() {
        return sessionRef;
    }

    public PunchType getPunchType() {
        return punchType;
    }

    public ChallengeType getChallengeType() {
        return challengeType;
    }

    public String getChallengeNonce() {
        return challengeNonce;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConsumedAt() {
        return consumedAt;
    }

    public ChallengeStatus getStatus() {
        return status;
    }

    public boolean isExpired(Instant now) {
        return now.isAfter(expiresAt);
    }

    public void consume(Instant at) {
        this.status = ChallengeStatus.CONSUMED;
        this.consumedAt = at;
    }

    public void fail() {
        this.status = ChallengeStatus.FAILED;
    }

    public void expire() {
        this.status = ChallengeStatus.EXPIRED;
    }
}
