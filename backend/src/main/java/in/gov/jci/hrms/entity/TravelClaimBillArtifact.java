package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** Immutable rendered TA/DA bill and its server-side download audit. */
@Entity
@Table(name = "travel_claim_bill_artifacts")
public class TravelClaimBillArtifact {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "claim_id") private TravelClaim claim;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "calculation_snapshot_id") private TravelClaimCalculationSnapshot calculationSnapshot;
    @Column(name = "calculation_snapshot_version", nullable = false) private Integer calculationSnapshotVersion;
    @Column(name = "content_hash", nullable = false) private String contentHash;
    @Column(name = "generated_at", nullable = false) private Instant generatedAt;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "downloaded_by_employee_id") private Employee downloadedByEmployee;
    @Column(name = "downloaded_by_username", nullable = false) private String downloadedByUsername;
    @Column(name = "downloaded_at", nullable = false) private Instant downloadedAt;
    // No @Lob: under the PostgreSQL dialect that maps a plain byte[] to BYTEA (matching V216's column
    // type) - @Lob instead maps to large-object OID, which fails schema validation against BYTEA.
    @Column(name = "pdf_content", nullable = false) private byte[] pdfContent;
    public TravelClaim getClaim(){ return claim; } public void setClaim(TravelClaim v){claim=v;}
    public TravelClaimCalculationSnapshot getCalculationSnapshot(){return calculationSnapshot;} public void setCalculationSnapshot(TravelClaimCalculationSnapshot v){calculationSnapshot=v;}
    public void setCalculationSnapshotVersion(Integer v){calculationSnapshotVersion=v;} public void setContentHash(String v){contentHash=v;}
    public void setGeneratedAt(Instant v){generatedAt=v;} public void setDownloadedByEmployee(Employee v){downloadedByEmployee=v;}
    public void setDownloadedByUsername(String v){downloadedByUsername=v;} public void setDownloadedAt(Instant v){downloadedAt=v;}
    public byte[] getPdfContent(){return pdfContent;} public void setPdfContent(byte[] v){pdfContent=v;}
}
