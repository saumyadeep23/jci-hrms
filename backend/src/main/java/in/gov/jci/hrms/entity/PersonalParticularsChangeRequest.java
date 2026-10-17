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
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An employee-initiated (or HR-recorded-on-behalf-of) correction request
 * against one of the three RESTRICTED_CHANGE_REQUEST-governed Personal &amp;
 * Bio-Data attributes (PIMS Personal Particulars Phase 2, V127) - Sports
 * Quota, Ex-Servicemen, or the composite Disability Particulars group.
 * Mirrors CpfTransactionDispute's self-raise/HR-adjudicate shape, simplified
 * to this domain's own state machine (see PersonalParticularsChangeRequestStatus).
 *
 * <h2>Atomicity (Spec Section 92)</h2>
 * {@code currentSnapshot}/{@code requestedValues} always carry the FULL
 * related group for the request's {@code particularType} (all three
 * disability fields together, never just one) - see
 * {@code PersonalParticularsSnapshot}. There is no per-field partial-approval
 * path.
 *
 * <h2>Staleness guard (Spec Section 92, DIS29)</h2>
 * {@code currentSnapshot} is compared against the employee's actual current
 * {@link EmployeeSocialProfile} state at approval time
 * (PersonalParticularsChangeRequestService.approve) - if they differ, the
 * underlying record changed after this request was raised and approval is
 * refused rather than silently overwriting newer data.
 *
 * <h2>Audit (DIS33)</h2>
 * Implements the same {@code Auditable} mechanism as CpfTransactionDispute -
 * every create/status-change is captured automatically.
 */
@Entity
@Table(name = "personal_particulars_change_requests")
@EntityListeners(AuditableEntityListener.class)
public class PersonalParticularsChangeRequest implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "particular_type", nullable = false, length = 30, columnDefinition = "VARCHAR")
    private PersonalParticularType particularType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, columnDefinition = "VARCHAR")
    private PersonalParticularsChangeRequestStatus status = PersonalParticularsChangeRequestStatus.PENDING;

    @Column(name = "current_snapshot", nullable = false, columnDefinition = "TEXT")
    private String currentSnapshot;

    @Column(name = "requested_values", nullable = false, columnDefinition = "TEXT")
    private String requestedValues;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "attachment_s3_key", length = 500)
    private String attachmentS3Key;

    @Column(name = "attachment_original_filename", length = 255)
    private String attachmentOriginalFilename;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "raised_by", nullable = false)
    private Employee raisedBy;

    @Column(name = "raised_at", nullable = false)
    private Instant raisedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private Employee reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_remarks", columnDefinition = "TEXT")
    private String reviewRemarks;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected PersonalParticularsChangeRequest() {
    }

    public PersonalParticularsChangeRequest(String requestNumber, Employee employee, PersonalParticularType particularType,
                                             String currentSnapshot, String requestedValues, String reason, Employee raisedBy) {
        this.requestNumber = requestNumber;
        this.employee = employee;
        this.particularType = particularType;
        this.currentSnapshot = currentSnapshot;
        this.requestedValues = requestedValues;
        this.reason = reason;
        this.raisedBy = raisedBy;
        this.raisedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getRequestNumber() {
        return requestNumber;
    }

    public Employee getEmployee() {
        return employee;
    }

    public PersonalParticularType getParticularType() {
        return particularType;
    }

    public PersonalParticularsChangeRequestStatus getStatus() {
        return status;
    }

    public void setStatus(PersonalParticularsChangeRequestStatus status) {
        this.status = status;
    }

    public String getCurrentSnapshot() {
        return currentSnapshot;
    }

    public String getRequestedValues() {
        return requestedValues;
    }

    public String getReason() {
        return reason;
    }

    public String getAttachmentS3Key() {
        return attachmentS3Key;
    }

    public void setAttachmentS3Key(String attachmentS3Key) {
        this.attachmentS3Key = attachmentS3Key;
    }

    public String getAttachmentOriginalFilename() {
        return attachmentOriginalFilename;
    }

    public void setAttachmentOriginalFilename(String attachmentOriginalFilename) {
        this.attachmentOriginalFilename = attachmentOriginalFilename;
    }

    public Employee getRaisedBy() {
        return raisedBy;
    }

    public Instant getRaisedAt() {
        return raisedAt;
    }

    public Employee getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(Employee reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getReviewRemarks() {
        return reviewRemarks;
    }

    public void setReviewRemarks(String reviewRemarks) {
        this.reviewRemarks = reviewRemarks;
    }

    public Long getVersion() {
        return version;
    }

    @Override
    public String auditEntityName() {
        return "PersonalParticularsChangeRequest";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("requestNumber", requestNumber);
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("particularType", particularType);
        snapshot.put("status", status);
        snapshot.put("requestedValues", requestedValues);
        snapshot.put("reviewedBy", reviewedBy != null ? reviewedBy.getId() : null);
        snapshot.put("reviewedAt", reviewedAt);
        return snapshot;
    }
}
