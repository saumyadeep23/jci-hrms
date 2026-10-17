package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.time.Instant; import java.util.UUID;
/** Immutable approved panel header; this is a decision, never an appointment. */
@Entity @Table(name="rp_case_panels") public class RpPanelResult {
 @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="case_id",nullable=false) private RpCase caseRecord;
 @Column(name="panel_type",nullable=false) private String panelType="MAIN";
 @Column(name="panel_status",nullable=false) private String panelStatus="DRAFT";
 @Column(name="valid_until") private Instant validUntil;
 @Column(name="approved_by") private String approvedBy; @Column(name="approved_at") private Instant approvedAt;
 protected RpPanelResult(){} public RpPanelResult(RpCase c){caseRecord=c;} public void approve(String actor,Instant until){panelStatus="APPROVED";approvedBy=actor;approvedAt=Instant.now();validUntil=until;}
 public RpCase getCaseRecord(){return caseRecord;} public String getPanelStatus(){return panelStatus;} public Instant getValidUntil(){return validUntil;}
}
