package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Audit trail, mirroring {@code employee_cea_claim_actions}/{@code travel_claim_actions}'s shape -
 * written inline inside the same transaction as every state transition, never via a listener/aspect.
 * Actor identity is denormalized at write time (code/name alongside the id) the same way those tables
 * do it.
 */
@Entity
@Table(name = "remittance_actions")
public class RemittanceAction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id")
    private Long batchId;

    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "action_type", nullable = false, length = 40)
    private String actionType;

    @Column(name = "actor_employee_id", nullable = false)
    private Long actorEmployeeId;

    @Column(name = "actor_employee_code", nullable = false, length = 50)
    private String actorEmployeeCode;

    @Column(name = "actor_full_name", nullable = false, length = 150)
    private String actorFullName;

    @Column(name = "from_status", length = 30)
    private String fromStatus;

    @Column(name = "to_status", length = 30)
    private String toStatus;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Column(name = "source_reference", length = 200)
    private String sourceReference;

    @Column(name = "payment_reference", length = 120)
    private String paymentReference;

    @Column(name = "acted_at", insertable = false, updatable = false)
    private Instant actedAt;

    protected RemittanceAction() {
    }

    public RemittanceAction(Long batchId, Long itemId, String actionType, Employee actor, String fromStatus,
                             String toStatus, String remarks, String sourceReference, String paymentReference) {
        this.batchId = batchId;
        this.itemId = itemId;
        this.actionType = actionType;
        this.actorEmployeeId = actor.getId();
        this.actorEmployeeCode = actor.getEmployeeCode();
        this.actorFullName = actor.getFullName();
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.remarks = remarks;
        this.sourceReference = sourceReference;
        this.paymentReference = paymentReference;
    }

    public Long getId() { return id; }
    public Long getBatchId() { return batchId; }
    public Long getItemId() { return itemId; }
    public String getActionType() { return actionType; }
    public Long getActorEmployeeId() { return actorEmployeeId; }
    public String getFromStatus() { return fromStatus; }
    public String getToStatus() { return toStatus; }
    public String getRemarks() { return remarks; }
    public String getSourceReference() { return sourceReference; }
    public String getPaymentReference() { return paymentReference; }
    public Instant getActedAt() { return actedAt; }
}
