package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An append-only mobile clock-in/out log entry (no updated_at/deleted_at
 * column - unlike most other tables in this schema, punches are never
 * edited or soft-deleted once recorded). is_within_geofence/review_status
 * are computed at write time by GeofenceService/MobilePunchService, not
 * caller-supplied.
 */
@Entity
@Table(name = "mobile_punches")
@EntityListeners(AuditableEntityListener.class)
public class MobilePunch implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "punch_time", nullable = false)
    private Instant punchTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "punch_type", nullable = false, length = 3)
    private PunchType punchType;

    @Column(name = "latitude", nullable = false, precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(name = "longitude", nullable = false, precision = 9, scale = 6)
    private BigDecimal longitude;

    // Browser geolocation may legitimately report a degraded accuracy far above
    // 9,999.99 metres. Keep the raw measurement as evidence; policy evaluation
    // must decide usability separately rather than truncating this value.
    @Column(name = "accuracy_meters")
    private BigDecimal accuracyMeters;

    @Column(name = "is_within_geofence", nullable = false)
    private boolean withinGeofence;

    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 20)
    private ReviewStatus reviewStatus;

    @Column(name = "device_id", length = 100)
    private String deviceId;

    @Column(name = "photo_s3_key", length = 255)
    private String photoS3Key;

    /** Stable client idempotency key: a retry of the same event carries the same value (unique per employee in the database). */
    @Column(name = "client_uuid")
    private java.util.UUID clientUuid;

    /** The shift-attributed business date (overnight shifts belong to the date the shift STARTED); decided once, at write time. */
    @Column(name = "attendance_date")
    private java.time.LocalDate attendanceDate;

    @Column(name = "client_captured_at")
    private Instant clientCapturedAt;

    @Column(name = "server_received_at")
    private Instant serverReceivedAt;

    /** server receipt minus client capture, seconds. Evidence only - the punch time itself is never rewritten. */
    @Column(name = "clock_skew_seconds")
    private Integer clockSkewSeconds;

    @Column(name = "client_utc_offset_minutes")
    private Integer clientUtcOffsetMinutes;

    @Column(name = "device_sequence")
    private Long deviceSequence;

    /** ONLINE or OFFLINE_SYNC. */
    @Column(name = "source", nullable = false, length = 20)
    private String source = "ONLINE";

    @Column(name = "registered_device_id")
    private Long registeredDeviceId;

    /** NOT_PERFORMED / MATCHED / MISMATCH / TEMPLATE_MISSING / PROBE_INVALID. The template and probe themselves are never stored here. */
    @Column(name = "verification_result", nullable = false, length = 30)
    private String verificationResult = "NOT_PERFORMED";

    @Column(name = "verification_score", precision = 6, scale = 4)
    private BigDecimal verificationScore;

    @Column(name = "suspicion_flags", length = 200)
    private String suspicionFlags;

    @Column(name = "rejection_code", length = 60)
    private String rejectionCode;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MobilePunch() {
    }

    public MobilePunch(Employee employee, Instant punchTime, PunchType punchType,
                        BigDecimal latitude, BigDecimal longitude, boolean withinGeofence, ReviewStatus reviewStatus) {
        this.employee = employee;
        this.punchTime = punchTime;
        this.punchType = punchType;
        this.latitude = latitude;
        this.longitude = longitude;
        this.withinGeofence = withinGeofence;
        this.reviewStatus = reviewStatus;
    }

    public Long getId() {
        return id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public Instant getPunchTime() {
        return punchTime;
    }

    public PunchType getPunchType() {
        return punchType;
    }

    public BigDecimal getLatitude() {
        return latitude;
    }

    public BigDecimal getLongitude() {
        return longitude;
    }

    public BigDecimal getAccuracyMeters() {
        return accuracyMeters;
    }

    public void setAccuracyMeters(BigDecimal accuracyMeters) {
        this.accuracyMeters = accuracyMeters;
    }

    public boolean isWithinGeofence() {
        return withinGeofence;
    }

    public ReviewStatus getReviewStatus() {
        return reviewStatus;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getPhotoS3Key() {
        return photoS3Key;
    }

    public void setPhotoS3Key(String photoS3Key) {
        this.photoS3Key = photoS3Key;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public java.util.UUID getClientUuid() { return clientUuid; }
    public void setClientUuid(java.util.UUID clientUuid) { this.clientUuid = clientUuid; }
    public java.time.LocalDate getAttendanceDate() { return attendanceDate; }
    public void setAttendanceDate(java.time.LocalDate attendanceDate) { this.attendanceDate = attendanceDate; }
    public Instant getClientCapturedAt() { return clientCapturedAt; }
    public void setClientCapturedAt(Instant clientCapturedAt) { this.clientCapturedAt = clientCapturedAt; }
    public Instant getServerReceivedAt() { return serverReceivedAt; }
    public void setServerReceivedAt(Instant serverReceivedAt) { this.serverReceivedAt = serverReceivedAt; }
    public Integer getClockSkewSeconds() { return clockSkewSeconds; }
    public void setClockSkewSeconds(Integer clockSkewSeconds) { this.clockSkewSeconds = clockSkewSeconds; }
    public Integer getClientUtcOffsetMinutes() { return clientUtcOffsetMinutes; }
    public void setClientUtcOffsetMinutes(Integer clientUtcOffsetMinutes) { this.clientUtcOffsetMinutes = clientUtcOffsetMinutes; }
    public Long getDeviceSequence() { return deviceSequence; }
    public void setDeviceSequence(Long deviceSequence) { this.deviceSequence = deviceSequence; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Long getRegisteredDeviceId() { return registeredDeviceId; }
    public void setRegisteredDeviceId(Long registeredDeviceId) { this.registeredDeviceId = registeredDeviceId; }
    public String getVerificationResult() { return verificationResult; }
    public void setVerificationResult(String verificationResult) { this.verificationResult = verificationResult; }
    public BigDecimal getVerificationScore() { return verificationScore; }
    public void setVerificationScore(BigDecimal verificationScore) { this.verificationScore = verificationScore; }
    public String getSuspicionFlags() { return suspicionFlags; }
    public void setSuspicionFlags(String suspicionFlags) { this.suspicionFlags = suspicionFlags; }
    public String getRejectionCode() { return rejectionCode; }
    public void setRejectionCode(String rejectionCode) { this.rejectionCode = rejectionCode; }

    @Override
    public String auditEntityName() {
        return "MobilePunch";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("punchTime", punchTime);
        snapshot.put("punchType", punchType);
        snapshot.put("latitude", latitude);
        snapshot.put("longitude", longitude);
        snapshot.put("isWithinGeofence", withinGeofence);
        snapshot.put("reviewStatus", reviewStatus);
        snapshot.put("deviceId", deviceId);
        return snapshot;
    }
}
