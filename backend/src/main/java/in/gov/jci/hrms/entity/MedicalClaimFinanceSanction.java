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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * MED-6: one immutable Finance sanction decision - gross/TDS/advance-adjustment/net kept
 * separately visible, net always exactly gross - tds - advance (enforced by a DB CHECK too). A
 * resubmission OR a same-version correction both create a NEW row rather than updating this one,
 * so MED-7's DF/MD gate can tie its decisions to the exact sanction and correctly invalidate on
 * any material revision (not just a version bump) - see V258's migration comment.
 */
@Entity
@Table(name = "medical_claim_finance_sanctions")
public class MedicalClaimFinanceSanction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private MedicalClaim claim;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_id", nullable = false)
    private MedicalClaimSubmission submission;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sanctioned_by_employee_id", nullable = false)
    private Employee sanctionedBy;

    @Column(name = "sanctioned_at", nullable = false)
    private Instant sanctionedAt;

    @Column(name = "gross_sanctioned_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal grossSanctionedAmount;

    @Column(name = "tds_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal tdsAmount;

    @Column(name = "advance_adjustment_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal advanceAdjustmentAmount;

    @Column(name = "net_payable_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal netPayableAmount;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    protected MedicalClaimFinanceSanction() {
    }

    public MedicalClaimFinanceSanction(MedicalClaim claim, MedicalClaimSubmission submission, Employee sanctionedBy,
                                        Instant sanctionedAt, BigDecimal grossSanctionedAmount, BigDecimal tdsAmount,
                                        BigDecimal advanceAdjustmentAmount, BigDecimal netPayableAmount, String remarks) {
        this.claim = claim;
        this.submission = submission;
        this.sanctionedBy = sanctionedBy;
        this.sanctionedAt = sanctionedAt;
        this.grossSanctionedAmount = grossSanctionedAmount;
        this.tdsAmount = tdsAmount;
        this.advanceAdjustmentAmount = advanceAdjustmentAmount;
        this.netPayableAmount = netPayableAmount;
        this.remarks = remarks;
    }

    public Long getId() { return id; }
    public MedicalClaim getClaim() { return claim; }
    public MedicalClaimSubmission getSubmission() { return submission; }
    public Employee getSanctionedBy() { return sanctionedBy; }
    public Instant getSanctionedAt() { return sanctionedAt; }
    public BigDecimal getGrossSanctionedAmount() { return grossSanctionedAmount; }
    public BigDecimal getTdsAmount() { return tdsAmount; }
    public BigDecimal getAdvanceAdjustmentAmount() { return advanceAdjustmentAmount; }
    public BigDecimal getNetPayableAmount() { return netPayableAmount; }
    public String getRemarks() { return remarks; }
}
