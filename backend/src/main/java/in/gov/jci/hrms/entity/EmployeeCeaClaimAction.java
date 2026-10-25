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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * V264: immutable, INSERT-only audit record of one step in a {@link EmployeeCeaClaim}'s lifecycle -
 * mirrors {@code MedicalClaimAction}/{@code TravelClaimAction}. Backs the Claim Log &amp; Trail tab
 * and the Claim Register's per-claim audit logbook; {@code EmployeeCeaClaim} separately keeps its
 * existing generic {@code Auditable} field-diff logging into {@code audit_logs} - the two mechanisms
 * are deliberately kept side by side, same as every other claim-lifecycle module in this codebase.
 *
 * <p>actorEmployeeCode/actorFullName are denormalized at write time so the trail survives the
 * employee's own code or name changing later. "Role" is deliberately not a stored column - it is
 * derived from {@code actionType} at read time (see {@code CeaClaimActionResponse}), since a stored
 * RBAC role would describe the actor's current roles, not necessarily the capacity they acted in.
 */
@Entity
@Table(name = "employee_cea_claim_actions")
public class EmployeeCeaClaimAction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private EmployeeCeaClaim claim;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 30)
    private CeaClaimActionType actionType;

    @Column(name = "actor_employee_id", nullable = false)
    private Long actorEmployeeId;

    @Column(name = "actor_employee_code", nullable = false, length = 20)
    private String actorEmployeeCode;

    @Column(name = "actor_full_name", nullable = false, length = 200)
    private String actorFullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 30)
    private CeaClaimStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 30)
    private CeaClaimStatus toStatus;

    @Column(name = "claimed_amount", precision = 12, scale = 2)
    private BigDecimal claimedAmount;

    @Column(name = "admissible_amount", precision = 12, scale = 2)
    private BigDecimal admissibleAmount;

    @Column(name = "passed_amount", precision = 12, scale = 2)
    private BigDecimal passedAmount;

    @Column(name = "remarks")
    private String remarks;

    @Column(name = "acted_at", nullable = false, updatable = false)
    private Instant actedAt = Instant.now();

    protected EmployeeCeaClaimAction() {
    }

    public EmployeeCeaClaimAction(EmployeeCeaClaim claim, CeaClaimActionType actionType, Employee actor,
                                   CeaClaimStatus fromStatus, CeaClaimStatus toStatus,
                                   BigDecimal claimedAmount, BigDecimal admissibleAmount, BigDecimal passedAmount,
                                   String remarks) {
        this.claim = claim;
        this.actionType = actionType;
        this.actorEmployeeId = actor.getId();
        this.actorEmployeeCode = actor.getEmployeeCode();
        this.actorFullName = actor.getFullName();
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.claimedAmount = claimedAmount;
        this.admissibleAmount = admissibleAmount;
        this.passedAmount = passedAmount;
        this.remarks = remarks;
    }

    public Long getId() { return id; }
    public EmployeeCeaClaim getClaim() { return claim; }
    public CeaClaimActionType getActionType() { return actionType; }
    public Long getActorEmployeeId() { return actorEmployeeId; }
    public String getActorEmployeeCode() { return actorEmployeeCode; }
    public String getActorFullName() { return actorFullName; }
    public CeaClaimStatus getFromStatus() { return fromStatus; }
    public CeaClaimStatus getToStatus() { return toStatus; }
    public BigDecimal getClaimedAmount() { return claimedAmount; }
    public BigDecimal getAdmissibleAmount() { return admissibleAmount; }
    public BigDecimal getPassedAmount() { return passedAmount; }
    public String getRemarks() { return remarks; }
    public Instant getActedAt() { return actedAt; }
}
