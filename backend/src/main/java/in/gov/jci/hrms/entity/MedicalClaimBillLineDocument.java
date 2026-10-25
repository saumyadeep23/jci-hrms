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

/**
 * MED-3: many-to-many link between a {@link MedicalClaimBillLine} and a {@link MedicalClaimDocument},
 * with its own optional page range - one document may support several lines (e.g. a multi-item
 * pharmacy invoice) and one line may cite several documents (e.g. a prescription plus its receipt).
 */
@Entity
@Table(name = "medical_claim_bill_line_documents")
public class MedicalClaimBillLineDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bill_line_id", nullable = false)
    private MedicalClaimBillLine billLine;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_document_id", nullable = false)
    private MedicalClaimDocument claimDocument;

    @Column(name = "page_start")
    private Integer pageStart;

    @Column(name = "page_end")
    private Integer pageEnd;

    protected MedicalClaimBillLineDocument() {
    }

    public MedicalClaimBillLineDocument(MedicalClaimBillLine billLine, MedicalClaimDocument claimDocument,
                                         Integer pageStart, Integer pageEnd) {
        this.billLine = billLine;
        this.claimDocument = claimDocument;
        this.pageStart = pageStart;
        this.pageEnd = pageEnd;
    }

    public Long getId() {
        return id;
    }

    public MedicalClaimBillLine getBillLine() {
        return billLine;
    }

    public MedicalClaimDocument getClaimDocument() {
        return claimDocument;
    }

    public Integer getPageStart() {
        return pageStart;
    }

    public Integer getPageEnd() {
        return pageEnd;
    }
}
