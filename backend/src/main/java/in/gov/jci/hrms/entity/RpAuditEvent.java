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

/** Append-only audit trail for R&P rule set workflow events. */
@Entity
@Table(name = "post_rp_audit_event")
public class RpAuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_type", nullable = false, length = 50)
    private String eventType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rule_set_id")
    private RpPromotionRuleSet ruleSet;

    @Column(name = "rule_set_code", length = 30)
    private String ruleSetCode;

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

    protected RpAuditEvent() {}

    public RpAuditEvent(String eventType, RpPromotionRuleSet ruleSet,
                         String actor, String requestRef,
                         String beforeState, String afterState, String remarks) {
        this.eventType = eventType;
        this.ruleSet = ruleSet;
        this.ruleSetCode = ruleSet != null ? ruleSet.getRuleSetCode() : null;
        this.actor = actor;
        this.requestRef = requestRef;
        this.beforeState = beforeState;
        this.afterState = afterState;
        this.remarks = remarks;
    }

    public Long getId() { return id; }
    public String getEventType() { return eventType; }
    public RpPromotionRuleSet getRuleSet() { return ruleSet; }
    public String getRuleSetCode() { return ruleSetCode; }
    public Instant getEventAt() { return eventAt; }
    public String getActor() { return actor; }
    public String getRequestRef() { return requestRef; }
    public String getBeforeState() { return beforeState; }
    public String getAfterState() { return afterState; }
    public String getRemarks() { return remarks; }
}
