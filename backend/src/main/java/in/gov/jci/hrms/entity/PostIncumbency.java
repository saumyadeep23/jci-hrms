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
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Records who occupies a PostMaster seat, and how (SUBSTANTIVE vs a
 * temporary charge). At most one active SUBSTANTIVE incumbency per post is
 * enforced both here (PostIncumbencyService auto-closes the prior one on a
 * new Substantive appointment) and by a partial unique index in the V6
 * migration as a DB-level backstop.
 */
@Entity
@Table(name = "post_incumbency")
@SQLRestriction("deleted_at IS NULL")
@EntityListeners(AuditableEntityListener.class)
public class PostIncumbency implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "assignment_type", nullable = false, length = 20)
    private AssignmentType assignmentType;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "order_reference", length = 100)
    private String orderReference;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /** Traceability back to the POST-07 movement request that created this row. */
    @Column(name = "movement_request_id")
    private Long movementRequestId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected PostIncumbency() {
    }

    public PostIncumbency(PostMaster post, Employee employee, AssignmentType assignmentType, LocalDate startDate) {
        this.post = post;
        this.employee = employee;
        this.assignmentType = assignmentType;
        this.startDate = startDate;
    }

    public Long getId() {
        return id;
    }

    public PostMaster getPost() {
        return post;
    }

    public void setPost(PostMaster post) {
        this.post = post;
    }

    public Employee getEmployee() {
        return employee;
    }

    public void setEmployee(Employee employee) {
        this.employee = employee;
    }

    public AssignmentType getAssignmentType() {
        return assignmentType;
    }

    public void setAssignmentType(AssignmentType assignmentType) {
        this.assignmentType = assignmentType;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public void setOrderReference(String orderReference) {
        this.orderReference = orderReference;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Long getMovementRequestId() {
        return movementRequestId;
    }

    public void setMovementRequestId(Long movementRequestId) {
        this.movementRequestId = movementRequestId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    @Override
    public String auditEntityName() {
        return "PostIncumbency";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("postId", post != null ? post.getId() : null);
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("assignmentType", assignmentType);
        snapshot.put("startDate", startDate);
        snapshot.put("endDate", endDate);
        snapshot.put("orderReference", orderReference);
        snapshot.put("active", active);
        snapshot.put("movementRequestId", movementRequestId);
        snapshot.put("deletedAt", deletedAt);
        return snapshot;
    }
}
