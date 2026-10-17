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

/** Append-only audit trail for governed post actions. */
@Entity
@Table(name = "post_audit_event")
public class PostAuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id")
    private PostMaster post;

    /**
     * Legacy POST-01 audit tables retain the permanent post number as part of every immutable
     * event row and make this column NOT NULL.  POST-02's clean-table shape does not require it,
     * but new governed events must carry the same immutable identifier when the column exists.
     */
    @Column(name = "post_number", length = 10)
    private String postNumber;

    @Column(name = "event_type", nullable = false, length = 50)
    private String eventType;

    @CreationTimestamp
    @Column(name = "event_at", nullable = false, updatable = false)
    private Instant eventAt;

    @Column(name = "actor", length = 100)
    private String actor;

    @Column(name = "request_ref", length = 50)
    private String requestRef;

    @Column(name = "before_state", columnDefinition = "TEXT")
    private String beforeState;

    @Column(name = "after_state", columnDefinition = "TEXT")
    private String afterState;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    protected PostAuditEvent() {
    }

    public PostAuditEvent(PostMaster post, String eventType, String actor,
                          String requestRef, String beforeState, String afterState, String remarks) {
        this.post = post;
        this.postNumber = post != null ? post.getPostNumber() : null;
        this.eventType = eventType;
        this.actor = actor;
        this.requestRef = requestRef;
        this.beforeState = beforeState;
        this.afterState = afterState;
        this.remarks = remarks;
    }

    public Long getId() { return id; }
    public PostMaster getPost() { return post; }
    public String getPostNumber() { return postNumber; }
    public String getEventType() { return eventType; }
    public Instant getEventAt() { return eventAt; }
    public String getActor() { return actor; }
    public String getRequestRef() { return requestRef; }
    public String getBeforeState() { return beforeState; }
    public String getAfterState() { return afterState; }
    public String getRemarks() { return remarks; }
}
