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
 * PIMS Phase 2B-2 (Spec Section 7) - an employee-initiated request to add a
 * new {@link EmployeeQualification} or correct an existing one. Reuses
 * {@code EmployeeQualificationService.create()}/{@code update()} on approval
 * (QualificationChangeRequestService), never a parallel implementation of
 * the same validation. A single existing qualification entity, never
 * flattened into arbitrary independent string fields - see
 * {@code requestedPayload} (a serialized {@code QualificationRequest}).
 */
@Entity
@Table(name = "qualification_change_requests")
@EntityListeners(AuditableEntityListener.class)
public class QualificationChangeRequest implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 10, columnDefinition = "VARCHAR")
    private QualificationChangeRequestType requestType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "existing_qualification_id")
    private EmployeeQualification existingQualification;

    @Column(name = "current_snapshot", columnDefinition = "TEXT")
    private String currentSnapshot;

    @Column(name = "requested_payload", nullable = false, columnDefinition = "TEXT")
    private String requestedPayload;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "evidence_s3_key", length = 500)
    private String evidenceS3Key;

    @Column(name = "evidence_original_filename", length = 255)
    private String evidenceOriginalFilename;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, columnDefinition = "VARCHAR")
    private PersonnelChangeRequestStatus status = PersonnelChangeRequestStatus.PENDING;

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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resulting_qualification_id")
    private EmployeeQualification resultingQualification;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected QualificationChangeRequest() {
    }

    public QualificationChangeRequest(String requestNumber, Employee employee, QualificationChangeRequestType requestType,
                                       EmployeeQualification existingQualification, String currentSnapshot, String requestedPayload,
                                       String reason, Employee raisedBy) {
        this.requestNumber = requestNumber;
        this.employee = employee;
        this.requestType = requestType;
        this.existingQualification = existingQualification;
        this.currentSnapshot = currentSnapshot;
        this.requestedPayload = requestedPayload;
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

    public QualificationChangeRequestType getRequestType() {
        return requestType;
    }

    public EmployeeQualification getExistingQualification() {
        return existingQualification;
    }

    public String getCurrentSnapshot() {
        return currentSnapshot;
    }

    public String getRequestedPayload() {
        return requestedPayload;
    }

    public String getReason() {
        return reason;
    }

    public String getEvidenceS3Key() {
        return evidenceS3Key;
    }

    public void setEvidenceS3Key(String evidenceS3Key) {
        this.evidenceS3Key = evidenceS3Key;
    }

    public String getEvidenceOriginalFilename() {
        return evidenceOriginalFilename;
    }

    public void setEvidenceOriginalFilename(String evidenceOriginalFilename) {
        this.evidenceOriginalFilename = evidenceOriginalFilename;
    }

    public PersonnelChangeRequestStatus getStatus() {
        return status;
    }

    public void setStatus(PersonnelChangeRequestStatus status) {
        this.status = status;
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

    public EmployeeQualification getResultingQualification() {
        return resultingQualification;
    }

    public void setResultingQualification(EmployeeQualification resultingQualification) {
        this.resultingQualification = resultingQualification;
    }

    public Long getVersion() {
        return version;
    }

    @Override
    public String auditEntityName() {
        return "QualificationChangeRequest";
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
        snapshot.put("requestType", requestType);
        snapshot.put("status", status);
        snapshot.put("resultingQualificationId", resultingQualification != null ? resultingQualification.getId() : null);
        return snapshot;
    }
}
