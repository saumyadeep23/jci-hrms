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

/**
 * Effective-dated snapshot of a post's sanctioned attributes.  Created on every
 * approval action (new post or identity change).  The latest row with a null
 * effective_to is the current version.
 */
@Entity
@Table(name = "post_master_version")
public class PostMasterVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    /** Legacy per-post version retained alongside the governed version number. */
    @Column(name = "version_no")
    private int versionNo;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "snapshot_json", nullable = false, columnDefinition = "TEXT")
    private String snapshotJson;

    @Column(name = "changed_by", length = 100)
    private String changedBy;

    @CreationTimestamp
    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    @Column(name = "request_ref", length = 50)
    private String requestRef;

    // Required by established POST-01 version registers.  Keeping these in
    // the write model lets POST-02 approvals work against both schema shapes.
    @Column(name = "business_post_code", length = 50)
    private String businessPostCode;

    @Column(name = "title", length = 150)
    private String title;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "designation_id")
    private Long designationId;

    @Column(name = "post_status", length = 30)
    private String postStatus;

    @Column(name = "is_budgeted")
    private boolean budgeted;

    @Column(name = "change_reason", columnDefinition = "TEXT")
    private String changeReason;

    protected PostMasterVersion() {
    }

    public PostMasterVersion(PostMaster post, int versionNumber, LocalDate effectiveFrom,
                              String snapshotJson, String changedBy, String requestRef) {
        this.post = post;
        this.versionNumber = versionNumber;
        this.versionNo = versionNumber;
        this.effectiveFrom = effectiveFrom;
        this.snapshotJson = snapshotJson;
        this.changedBy = changedBy;
        this.requestRef = requestRef;
        this.businessPostCode = post.getBusinessPostCode();
        this.title = post.getTitle();
        this.departmentId = post.getDepartment().getId();
        this.designationId = post.getDesignation().getId();
        this.postStatus = post.getPostStatus();
        this.budgeted = post.isBudgeted();
        this.changeReason = requestRef != null ? "Approved post request " + requestRef : "Post approval";
    }

    public Long getId() { return id; }
    public PostMaster getPost() { return post; }
    public int getVersionNumber() { return versionNumber; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public String getSnapshotJson() { return snapshotJson; }
    public String getChangedBy() { return changedBy; }
    public Instant getChangedAt() { return changedAt; }
    public String getRequestRef() { return requestRef; }
}
