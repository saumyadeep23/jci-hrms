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
 * MED-5/6/7: immutable, INSERT-only audit record of a single Bill Section/Finance/Director
 * Finance/Managing Director decision on a {@link MedicalClaim} - mirrors {@code TravelClaimAction}.
 */
@Entity
@Table(name = "medical_claim_actions")
public class MedicalClaimAction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private MedicalClaim claim;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 40)
    private MedicalClaimActionType actionType;

    @Column(name = "actor_employee_id", nullable = false)
    private Long actorEmployeeId;

    @Column(name = "actor_employee_code", nullable = false, length = 20)
    private String actorEmployeeCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 30)
    private ReimbursementClaimStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 30)
    private ReimbursementClaimStatus toStatus;

    @Column(name = "action_reason")
    private String actionReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "supplementary_data", columnDefinition = "JSONB")
    private String supplementaryData;

    @Column(name = "acted_at", nullable = false, updatable = false)
    private Instant actedAt = Instant.now();

    protected MedicalClaimAction() {
    }

    public MedicalClaimAction(MedicalClaim claim, MedicalClaimActionType actionType, Employee actor,
                               ReimbursementClaimStatus fromStatus, ReimbursementClaimStatus toStatus,
                               String actionReason, String supplementaryData) {
        this.claim = claim;
        this.actionType = actionType;
        this.actorEmployeeId = actor.getId();
        this.actorEmployeeCode = actor.getEmployeeCode();
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actionReason = actionReason;
        this.supplementaryData = supplementaryData;
    }

    public Long getId() { return id; }
    public MedicalClaim getClaim() { return claim; }
    public MedicalClaimActionType getActionType() { return actionType; }
    public Long getActorEmployeeId() { return actorEmployeeId; }
    public String getActorEmployeeCode() { return actorEmployeeCode; }
    public ReimbursementClaimStatus getFromStatus() { return fromStatus; }
    public ReimbursementClaimStatus getToStatus() { return toStatus; }
    public String getActionReason() { return actionReason; }
    public String getSupplementaryData() { return supplementaryData; }
    public Instant getActedAt() { return actedAt; }
}
