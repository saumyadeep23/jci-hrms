package in.gov.jci.hrms.entity;
import jakarta.persistence.*;
import java.time.Instant;
import java.math.BigDecimal;
/** Component score and moderation evidence, mapped to V159. */
@Entity @Table(name="rp_case_assessment_scores",uniqueConstraints=@UniqueConstraint(columnNames={"case_candidate_snapshot_id","component_code"}))
public class RpCandidateScore {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="case_candidate_snapshot_id",nullable=false) private RpZoneCandidate candidate;
 @Column(name="component_code",nullable=false,length=50) private String componentCode;
 @Column(name="raw_score",nullable=false,precision=8,scale=2) private BigDecimal rawScore;
 @Column(name="moderated_score",precision=8,scale=2) private BigDecimal moderatedScore;
 @Column(name="moderation_justification") private String moderationJustification;
 @Column(name="recorded_by",nullable=false) private String recordedBy;
 @Column(name="recorded_at",nullable=false) private Instant recordedAt;
 protected RpCandidateScore(){} public RpCandidateScore(RpZoneCandidate c,String component,double raw,Double moderated,String reason,String actor){candidate=c;componentCode=component;rawScore=BigDecimal.valueOf(raw);moderatedScore=moderated==null?null:BigDecimal.valueOf(moderated);moderationJustification=reason;recordedBy=actor;recordedAt=Instant.now();}
}
