package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * IMMUTABLE - one row per material-field version of an item's payment instruction. Never updated;
 * a material change (amount, beneficiary bank identity, or payment method) creates a NEW revision
 * and sets {@link #supersededAt} on this one. {@code beneficiaryAccountNo}/{@code beneficiaryIfsc}
 * are always stored in full - masking is a response-layer concern only (see util.BankAccountMasking),
 * never applied to what is actually used to generate a payment instruction.
 * {@code sourceStatusAtCapture}/{@code sourceSignatureAtCapture} back the material-field revalidation
 * for sources with no {@code @Version} column (MedicalClaim, EmployeeCeaClaim, ClaimSupplementaryBill,
 * SupplementaryDisbursement, PayrollMonthlyRecord, TerminalSettlementBeneficiary); {@code
 * beneficiaryBankAccountVersion} backs it for the one source of beneficiary truth that does carry a
 * real {@code @Version} - {@link EmployeeBankAccount}.
 */
@Entity
@Table(name = "remittance_item_instruction_revisions")
public class RemittanceItemInstructionRevision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false, updatable = false)
    private Long itemId;

    @Column(name = "revision_no", nullable = false, updatable = false)
    private int revisionNo;

    @Column(name = "amount", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, updatable = false, length = 20)
    private RemittancePaymentMethod paymentMethod;

    @Column(name = "beneficiary_bank_account_id", updatable = false)
    private Long beneficiaryBankAccountId;

    @Column(name = "beneficiary_bank_account_version", updatable = false)
    private Long beneficiaryBankAccountVersion;

    @Column(name = "beneficiary_account_no", nullable = false, updatable = false, length = 40)
    private String beneficiaryAccountNo;

    @Column(name = "beneficiary_ifsc", nullable = false, updatable = false, length = 20)
    private String beneficiaryIfsc;

    @Column(name = "beneficiary_name", nullable = false, updatable = false, length = 150)
    private String beneficiaryName;

    @Column(name = "source_status_at_capture", nullable = false, updatable = false, length = 40)
    private String sourceStatusAtCapture;

    @Column(name = "source_signature_at_capture", nullable = false, updatable = false, length = 200)
    private String sourceSignatureAtCapture;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prepared_by", updatable = false)
    private Employee preparedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "authorized_by")
    private Employee authorizedBy;

    @Column(name = "authorized_at")
    private Instant authorizedAt;

    @Column(name = "superseded_at")
    private Instant supersededAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    protected RemittanceItemInstructionRevision() {
    }

    public RemittanceItemInstructionRevision(Long itemId, int revisionNo, BigDecimal amount, RemittancePaymentMethod paymentMethod,
                                              Long beneficiaryBankAccountId, Long beneficiaryBankAccountVersion,
                                              String beneficiaryAccountNo, String beneficiaryIfsc, String beneficiaryName,
                                              String sourceStatusAtCapture, String sourceSignatureAtCapture, Employee preparedBy) {
        this.itemId = itemId;
        this.revisionNo = revisionNo;
        this.amount = amount;
        this.paymentMethod = paymentMethod;
        this.beneficiaryBankAccountId = beneficiaryBankAccountId;
        this.beneficiaryBankAccountVersion = beneficiaryBankAccountVersion;
        this.beneficiaryAccountNo = beneficiaryAccountNo;
        this.beneficiaryIfsc = beneficiaryIfsc;
        this.beneficiaryName = beneficiaryName;
        this.sourceStatusAtCapture = sourceStatusAtCapture;
        this.sourceSignatureAtCapture = sourceSignatureAtCapture;
        this.preparedBy = preparedBy;
    }

    public Long getId() { return id; }
    public Long getItemId() { return itemId; }
    public int getRevisionNo() { return revisionNo; }
    public BigDecimal getAmount() { return amount; }
    public RemittancePaymentMethod getPaymentMethod() { return paymentMethod; }
    public Long getBeneficiaryBankAccountId() { return beneficiaryBankAccountId; }
    public Long getBeneficiaryBankAccountVersion() { return beneficiaryBankAccountVersion; }
    public String getBeneficiaryAccountNo() { return beneficiaryAccountNo; }
    public String getBeneficiaryIfsc() { return beneficiaryIfsc; }
    public String getBeneficiaryName() { return beneficiaryName; }
    public String getSourceStatusAtCapture() { return sourceStatusAtCapture; }
    public String getSourceSignatureAtCapture() { return sourceSignatureAtCapture; }
    public Employee getPreparedBy() { return preparedBy; }
    public Employee getAuthorizedBy() { return authorizedBy; }
    public Instant getAuthorizedAt() { return authorizedAt; }
    public Instant getSupersededAt() { return supersededAt; }

    public void authorize(Employee by) {
        this.authorizedBy = by;
        this.authorizedAt = Instant.now();
    }

    public void supersede() {
        this.supersededAt = Instant.now();
    }
}
