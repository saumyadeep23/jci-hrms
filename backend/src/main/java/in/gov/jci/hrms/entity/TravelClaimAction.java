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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Immutable audit record of a single TravelClaim workflow action - the employee-facing event
 * timeline required by the TA/DA &amp; LTC Claims spec. INSERT-only: no updates after creation.
 */
@Entity
@Table(name = "travel_claim_actions")
public class TravelClaimAction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private TravelClaim claim;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 30)
    private TravelClaimActionType actionType;

    @Column(name = "actor_employee_id", nullable = false)
    private Long actorEmployeeId;

    @Column(name = "actor_employee_code", nullable = false, length = 20)
    private String actorEmployeeCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 30)
    private TravelClaimStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 30)
    private TravelClaimStatus toStatus;

    @Column(name = "action_reason")
    private String actionReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "supplementary_data", columnDefinition = "JSONB")
    private String supplementaryData;

    @Column(name = "acted_at", nullable = false, updatable = false)
    private Instant actedAt = Instant.now();

    public TravelClaimAction() {}

    public Long getId() { return id; }

    public TravelClaim getClaim() { return claim; }
    public void setClaim(TravelClaim claim) { this.claim = claim; }

    public TravelClaimActionType getActionType() { return actionType; }
    public void setActionType(TravelClaimActionType actionType) { this.actionType = actionType; }

    public Long getActorEmployeeId() { return actorEmployeeId; }
    public void setActorEmployeeId(Long actorEmployeeId) { this.actorEmployeeId = actorEmployeeId; }

    public String getActorEmployeeCode() { return actorEmployeeCode; }
    public void setActorEmployeeCode(String actorEmployeeCode) { this.actorEmployeeCode = actorEmployeeCode; }

    public TravelClaimStatus getFromStatus() { return fromStatus; }
    public void setFromStatus(TravelClaimStatus fromStatus) { this.fromStatus = fromStatus; }

    public TravelClaimStatus getToStatus() { return toStatus; }
    public void setToStatus(TravelClaimStatus toStatus) { this.toStatus = toStatus; }

    public String getActionReason() { return actionReason; }
    public void setActionReason(String actionReason) { this.actionReason = actionReason; }

    public String getSupplementaryData() { return supplementaryData; }
    public void setSupplementaryData(String supplementaryData) { this.supplementaryData = supplementaryData; }

    public Instant getActedAt() { return actedAt; }
}
