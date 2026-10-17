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

    protected PostMasterVersion() {
    }

    public PostMasterVersion(PostMaster post, int versionNumber, LocalDate effectiveFrom,
                              String snapshotJson, String changedBy, String requestRef) {
        this.post = post;
        this.versionNumber = versionNumber;
        this.effectiveFrom = effectiveFrom;
        this.snapshotJson = snapshotJson;
        this.changedBy = changedBy;
        this.requestRef = requestRef;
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
