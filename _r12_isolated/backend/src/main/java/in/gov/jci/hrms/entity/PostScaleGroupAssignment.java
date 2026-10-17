package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/** Effective-dated link between a PostMaster seat and its SanctionedScaleGroup. */
@Entity
@Table(name = "post_scale_group_assignments")
public class PostScaleGroupAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private SanctionedScaleGroup group;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    /** Inclusive end of this assignment's business-date interval; null means open-ended. */
    @Column(name = "effective_end_date")
    private LocalDate effectiveEndDate;

    @Column(name = "assigned_by", nullable = false, length = 100)
    private String assignedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_request_id")
    private PostCreationRequest sourceRequest;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PostScaleGroupAssignment() {}

    public PostScaleGroupAssignment(PostMaster post, SanctionedScaleGroup group,
                                    LocalDate effectiveDate, String assignedBy,
                                    PostCreationRequest sourceRequest) {
        this.post = post;
        this.group = group;
        this.effectiveDate = effectiveDate;
        this.assignedBy = assignedBy;
        this.sourceRequest = sourceRequest;
    }

    public Long getId() { return id; }
    public PostMaster getPost() { return post; }
    public SanctionedScaleGroup getGroup() { return group; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public LocalDate getEffectiveEndDate() { return effectiveEndDate; }
    public void setEffectiveEndDate(LocalDate effectiveEndDate) { this.effectiveEndDate = effectiveEndDate; }
    public String getAssignedBy() { return assignedBy; }
    public PostCreationRequest getSourceRequest() { return sourceRequest; }
    public Instant getCreatedAt() { return createdAt; }
}
