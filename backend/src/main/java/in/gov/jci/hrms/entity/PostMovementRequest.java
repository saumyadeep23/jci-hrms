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
import jakarta.persistence.LockModeType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/**
 * POST-07 movement maker/checker request.
 *
 * <p>Substantive types (JOINING_POSTING, TRANSFER, PROMOTION, RELEASE) consume
 * or release substantive vacancy capacity and are subject to the one-active-per-employee
 * and one-active-per-post unique constraints. Non-substantive types (ADDITIONAL_CHARGE,
 * ACTING, LOOK_AFTER) do not affect vacancy counts and may stack.
 *
 * <p>On approval: if effectiveDate <= today, the incumbency rows are created / closed
 * immediately and the request transitions to EFFECTIVE. For future-dated approvals the
 * destination seat is set to APPROVED_PENDING and the request stays at APPROVED until
 * the checker (or a scheduled job) calls activate().
 */
@Entity
@Table(name = "post_movement_requests")
public class PostMovementRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, length = 30)
    private String requestNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, length = 20)
    private PostMovementType movementType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PostMovementRequestStatus status = PostMovementRequestStatus.DRAFT;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_post_id")
    private PostMaster sourcePost;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "destination_post_id")
    private PostMaster destinationPost;

    @Column(name = "effective_date")
    private LocalDate effectiveDate;

    @Column(name = "order_reference", length = 200)
    private String orderReference;

    @Column(name = "order_date")
    private LocalDate orderDate;

    @Column(name = "reason")
    private String reason;

    @Column(name = "remarks")
    private String remarks;

    @Column(name = "submitted_by", length = 100)
    private String submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_by", length = 100)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_remarks")
    private String reviewRemarks;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PostMovementRequest() {
    }

    public PostMovementRequest(String requestNumber, PostMovementType movementType,
                                Employee employee, PostMaster sourcePost, PostMaster destinationPost) {
        this.requestNumber = requestNumber;
        this.movementType = movementType;
        this.employee = employee;
        this.sourcePost = sourcePost;
        this.destinationPost = destinationPost;
    }

    public Long getId() { return id; }

    public String getRequestNumber() { return requestNumber; }

    public PostMovementType getMovementType() { return movementType; }

    public PostMovementRequestStatus getStatus() { return status; }
    public void setStatus(PostMovementRequestStatus status) { this.status = status; }

    public Employee getEmployee() { return employee; }

    public PostMaster getSourcePost() { return sourcePost; }
    public void setSourcePost(PostMaster sourcePost) { this.sourcePost = sourcePost; }

    public PostMaster getDestinationPost() { return destinationPost; }
    public void setDestinationPost(PostMaster destinationPost) { this.destinationPost = destinationPost; }

    public LocalDate getEffectiveDate() { return effectiveDate; }
    public void setEffectiveDate(LocalDate effectiveDate) { this.effectiveDate = effectiveDate; }

    public String getOrderReference() { return orderReference; }
    public void setOrderReference(String orderReference) { this.orderReference = orderReference; }

    public LocalDate getOrderDate() { return orderDate; }
    public void setOrderDate(LocalDate orderDate) { this.orderDate = orderDate; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public String getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(String submittedBy) { this.submittedBy = submittedBy; }

    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }

    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }

    public String getReviewRemarks() { return reviewRemarks; }
    public void setReviewRemarks(String reviewRemarks) { this.reviewRemarks = reviewRemarks; }

    public Long getVersion() { return version; }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
