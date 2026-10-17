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
 * PIMS Phase 2B-2 (Spec Section 5/6) - a whole-Family-Register-and-Nominees
 * composite change request. Carries the SAME payload shape the existing HR
 * "Save Changes" action already uses
 * ({@code EmployeeFamilyNomineeCompositeRequest}/{@code Response},
 * serialized as JSON) so approval can call
 * {@code EmployeeFamilyNomineeCompositeService.save()} unchanged - every
 * existing validation (PF/Gratuity 100% share-sum, single-instance FATHER/
 * MOTHER/SPOUSE relationships) applies identically, never reimplemented.
 * Family and Nominee changes travel together in one request because they
 * already share one save action and one consistency boundary in the
 * existing HR workflow (a nominee references a dependent by
 * dependentClientKey) - splitting them into two independent requests could
 * let one be approved without the other, an inconsistent intermediate
 * state the existing composite service was specifically designed to avoid.
 */
@Entity
@Table(name = "family_nominee_change_requests")
@EntityListeners(AuditableEntityListener.class)
public class FamilyNomineeChangeRequest implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "current_snapshot", nullable = false, columnDefinition = "TEXT")
    private String currentSnapshot;

    @Column(name = "requested_payload", nullable = false, columnDefinition = "TEXT")
    private String requestedPayload;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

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

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected FamilyNomineeChangeRequest() {
    }

    public FamilyNomineeChangeRequest(String requestNumber, Employee employee, String currentSnapshot, String requestedPayload,
                                       String reason, Employee raisedBy) {
        this.requestNumber = requestNumber;
        this.employee = employee;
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

    public String getCurrentSnapshot() {
        return currentSnapshot;
    }

    public String getRequestedPayload() {
        return requestedPayload;
    }

    public String getReason() {
        return reason;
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

    public Long getVersion() {
        return version;
    }

    @Override
    public String auditEntityName() {
        return "FamilyNomineeChangeRequest";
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
        snapshot.put("status", status);
        snapshot.put("reviewedBy", reviewedBy != null ? reviewedBy.getId() : null);
        return snapshot;
    }
}
