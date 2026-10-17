package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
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
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A device (phone, desktop, or biometric terminal) an employee has registered for attendance
 * punching, subject to admin review before it's meant to be trusted. An employee may have at
 * most 2 devices in the active set (PENDING_REVIEW/APPROVED) at once, and at least one APPROVED
 * device must be mobile - both rules are enforced in DeviceRegistrationService/
 * RegisteredDeviceService, with a DB trigger (V237) backing the 2-device cap as a defence-in-depth
 * backstop. The server-issued device credential is an asymmetric keypair: the device generates the
 * keypair itself (hardware-backed where available) and submits only the public key; the server
 * never sees or stores a private key.
 */
@Entity
@Table(name = "registered_devices")
@EntityListeners(AuditableEntityListener.class)
public class RegisteredDevice implements Auditable {

    private static final Set<DeviceType> MOBILE_TYPES = Set.of(DeviceType.ANDROID_MOBILE, DeviceType.IOS_MOBILE);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "device_name", nullable = false, length = 150)
    private String deviceName;

    @Enumerated(EnumType.STRING)
    @Column(name = "device_type", nullable = false, length = 30)
    private DeviceType deviceType;

    @Column(name = "device_identifier", nullable = false, length = 150)
    private String deviceIdentifier;

    @Column(name = "platform", length = 100)
    private String platform;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DeviceApprovalStatus status = DeviceApprovalStatus.PENDING_REVIEW;

    @Column(name = "is_mobile", nullable = false)
    private boolean mobile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaces_device_id")
    private RegisteredDevice replacesDevice;

    @Column(name = "rejected_reason", length = 500)
    private String rejectedReason;

    @Column(name = "suspended_reason", length = 500)
    private String suspendedReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private Employee reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by")
    private Employee approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "credential_id")
    private UUID credentialId;

    @Column(name = "public_key", columnDefinition = "text")
    private String publicKey;

    @Column(name = "key_algorithm", length = 20)
    private String keyAlgorithm;

    @Column(name = "credential_issued_at")
    private Instant credentialIssuedAt;

    @Column(name = "credential_revoked_at")
    private Instant credentialRevokedAt;

    @Column(name = "attestation_provider", length = 40)
    private String attestationProvider;

    @Column(name = "last_attestation_result", length = 20)
    private String lastAttestationResult;

    @Column(name = "last_attestation_checked_at")
    private Instant lastAttestationCheckedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RegisteredDevice() {
    }

    public RegisteredDevice(Employee employee, String deviceName, DeviceType deviceType, String deviceIdentifier, String platform) {
        this.employee = employee;
        this.deviceName = deviceName;
        this.deviceType = deviceType;
        this.deviceIdentifier = deviceIdentifier;
        this.platform = platform;
        this.mobile = MOBILE_TYPES.contains(deviceType);
    }

    public Long getId() {
        return id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public DeviceType getDeviceType() {
        return deviceType;
    }

    public String getDeviceIdentifier() {
        return deviceIdentifier;
    }

    public String getPlatform() {
        return platform;
    }

    public DeviceApprovalStatus getStatus() {
        return status;
    }

    public boolean isMobile() {
        return mobile;
    }

    public RegisteredDevice getReplacesDevice() {
        return replacesDevice;
    }

    public void setReplacesDevice(RegisteredDevice replacesDevice) {
        this.replacesDevice = replacesDevice;
    }

    public String getRejectedReason() {
        return rejectedReason;
    }

    public String getSuspendedReason() {
        return suspendedReason;
    }

    public Employee getReviewedBy() {
        return reviewedBy;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public Employee getApprovedBy() {
        return approvedBy;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public UUID getCredentialId() {
        return credentialId;
    }

    public String getPublicKey() {
        return publicKey;
    }

    public String getKeyAlgorithm() {
        return keyAlgorithm;
    }

    public Instant getCredentialIssuedAt() {
        return credentialIssuedAt;
    }

    public Instant getCredentialRevokedAt() {
        return credentialRevokedAt;
    }

    public String getAttestationProvider() {
        return attestationProvider;
    }

    public String getLastAttestationResult() {
        return lastAttestationResult;
    }

    public Instant getLastAttestationCheckedAt() {
        return lastAttestationCheckedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void approve(Employee approver, Instant at) {
        this.status = DeviceApprovalStatus.APPROVED;
        this.approvedBy = approver;
        this.approvedAt = at;
        this.reviewedBy = approver;
        this.reviewedAt = at;
        this.rejectedReason = null;
        this.suspendedReason = null;
    }

    public void reject(Employee reviewer, Instant at, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("DEVICE_REJECT_REASON_REQUIRED: a reason is mandatory to reject a device");
        }
        this.status = DeviceApprovalStatus.REJECTED;
        this.rejectedReason = reason.trim();
        this.reviewedBy = reviewer;
        this.reviewedAt = at;
    }

    public void suspend(Employee reviewer, Instant at, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("DEVICE_SUSPEND_REASON_REQUIRED: a reason is mandatory to suspend a device");
        }
        this.status = DeviceApprovalStatus.SUSPENDED;
        this.suspendedReason = reason.trim();
        this.reviewedBy = reviewer;
        this.reviewedAt = at;
    }

    public void revoke(Employee reviewer, Instant at) {
        this.status = DeviceApprovalStatus.REVOKED;
        this.credentialRevokedAt = at;
        this.reviewedBy = reviewer;
        this.reviewedAt = at;
    }

    /** System-initiated revoke (no human reviewer) - e.g. a device auto-revoked because its replacement was approved. */
    public void revoke() {
        this.status = DeviceApprovalStatus.REVOKED;
        this.credentialRevokedAt = Instant.now();
    }

    /** System-initiated revoke when a replacement device is approved (see DeviceRegistrationService). Distinct from an admin revoke() call only in audit narration, not in stored state. */
    public void revokeAsReplaced() {
        revoke();
    }

    /** Stores the device-submitted public key at REGISTRATION time (the private key never leaves the device). Not yet a trusted credential - see issueCredential(). */
    public void attachPublicKey(String publicKey, String keyAlgorithm) {
        this.publicKey = publicKey;
        this.keyAlgorithm = keyAlgorithm;
    }

    /** The server formally trusts the already-attached public key only once APPROVED - see RegisteredDeviceService.updateStatus(). */
    public void issueCredential(UUID credentialId, Instant at) {
        this.credentialId = credentialId;
        this.credentialIssuedAt = at;
        this.credentialRevokedAt = null;
    }

    public void recordAttestation(String provider, String result, Instant at) {
        this.attestationProvider = provider;
        this.lastAttestationResult = result;
        this.lastAttestationCheckedAt = at;
    }

    /** Re-submitting the same (employee, deviceIdentifier) pair - resets the approval lifecycle back to PENDING_REVIEW rather than leaving a stale APPROVED/REJECTED/SUSPENDED/REVOKED status on refreshed device details. */
    public void reRegister(String deviceName, DeviceType deviceType, String platform) {
        this.deviceName = deviceName;
        this.deviceType = deviceType;
        this.platform = platform;
        this.mobile = MOBILE_TYPES.contains(deviceType);
        this.status = DeviceApprovalStatus.PENDING_REVIEW;
        this.approvedBy = null;
        this.approvedAt = null;
        this.reviewedBy = null;
        this.reviewedAt = null;
        this.rejectedReason = null;
        this.suspendedReason = null;
        this.publicKey = null;
        this.keyAlgorithm = null;
        this.credentialId = null;
        this.credentialIssuedAt = null;
        this.credentialRevokedAt = null;
    }

    @Override
    public String auditEntityName() {
        return "RegisteredDevice";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("deviceName", deviceName);
        snapshot.put("deviceType", deviceType);
        snapshot.put("deviceIdentifier", deviceIdentifier);
        snapshot.put("platform", platform);
        snapshot.put("status", status);
        snapshot.put("isMobile", mobile);
        snapshot.put("replacesDeviceId", replacesDevice != null ? replacesDevice.getId() : null);
        snapshot.put("rejectedReason", rejectedReason);
        snapshot.put("suspendedReason", suspendedReason);
        snapshot.put("reviewedById", reviewedBy != null ? reviewedBy.getId() : null);
        snapshot.put("reviewedAt", reviewedAt);
        snapshot.put("approvedById", approvedBy != null ? approvedBy.getId() : null);
        snapshot.put("approvedAt", approvedAt);
        snapshot.put("credentialId", credentialId);
        snapshot.put("keyAlgorithm", keyAlgorithm);
        snapshot.put("attestationProvider", attestationProvider);
        snapshot.put("lastAttestationResult", lastAttestationResult);
        return snapshot;
    }
}
