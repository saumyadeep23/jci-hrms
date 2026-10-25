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

import java.time.Instant;

/**
 * MED-7: one immutable Director Finance or Managing Director decision, tied to the exact
 * {@link MedicalClaimFinanceSanction} reviewed (never the claim or submission version directly) -
 * see V259's migration comment for why. {@code decidingEmployeeId} is always the employee whose
 * identity {@link in.gov.jci.hrms.service.PostAuthorityResolver} resolved as the current holder of
 * {@code authorityType} at decision time - never merely "a user holding a Finance role".
 */
@Entity
@Table(name = "medical_claim_authority_decisions")
public class MedicalClaimAuthorityDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sanction_id", nullable = false)
    private MedicalClaimFinanceSanction sanction;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision_type", nullable = false, length = 20)
    private MedicalClaimAuthorityDecisionType decisionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "authority_type", nullable = false, length = 30)
    private PostAuthorityType authorityType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "deciding_employee_id", nullable = false)
    private Employee decidingEmployee;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Column(name = "decided_at", nullable = false)
    private Instant decidedAt;

    @Column(name = "cutoff_cycle_year")
    private Integer cutoffCycleYear;

    @Column(name = "cutoff_cycle_month")
    private Integer cutoffCycleMonth;

    protected MedicalClaimAuthorityDecision() {
    }

    public MedicalClaimAuthorityDecision(MedicalClaimFinanceSanction sanction, MedicalClaimAuthorityDecisionType decisionType,
                                          PostAuthorityType authorityType, Employee decidingEmployee, String remarks,
                                          Instant decidedAt, Integer cutoffCycleYear, Integer cutoffCycleMonth) {
        this.sanction = sanction;
        this.decisionType = decisionType;
        this.authorityType = authorityType;
        this.decidingEmployee = decidingEmployee;
        this.remarks = remarks;
        this.decidedAt = decidedAt;
        this.cutoffCycleYear = cutoffCycleYear;
        this.cutoffCycleMonth = cutoffCycleMonth;
    }

    public Long getId() { return id; }
    public MedicalClaimFinanceSanction getSanction() { return sanction; }
    public MedicalClaimAuthorityDecisionType getDecisionType() { return decisionType; }
    public PostAuthorityType getAuthorityType() { return authorityType; }
    public Employee getDecidingEmployee() { return decidingEmployee; }
    public String getRemarks() { return remarks; }
    public Instant getDecidedAt() { return decidedAt; }
    public Integer getCutoffCycleYear() { return cutoffCycleYear; }
    public Integer getCutoffCycleMonth() { return cutoffCycleMonth; }
}
