package in.gov.jci.hrms.entity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.util.Map;
/** Frozen candidate-zone row; mapped to V159's immutable candidate snapshot table. */
@Entity @Table(name="rp_case_candidate_snapshots", uniqueConstraints=@UniqueConstraint(columnNames={"case_id","employee_id"}))
public class RpZoneCandidate {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="case_id",nullable=false) private RpCase caseRecord;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="employee_id",nullable=false) private Employee employee;
 @Column(name="eligibility_status",nullable=false,length=30) private String eligibilityStatus;
 @Column(name="exclusion_reason",length=100) private String exclusionReason;
 @Column(name="seniority_rank") private Integer seniorityRank;
 @JdbcTypeCode(SqlTypes.JSON) @Column(name="snapshot_json",nullable=false,columnDefinition="jsonb") private Map<String,Object> snapshotJson;
 protected RpZoneCandidate() {}
 public RpZoneCandidate(RpCase c, Employee e, int rank, String status, String reason, Map<String,Object> snapshot) { caseRecord=c; employee=e; seniorityRank=rank; eligibilityStatus=status; exclusionReason=reason; snapshotJson=snapshot; }
 public Long getId(){return id;} public Integer getSeniorityRank(){return seniorityRank;} public String getEligibilityStatus(){return eligibilityStatus;}
 public Long getEmployeeId(){return employee.getId();} public java.util.UUID getCaseId(){return caseRecord.getId();}
 public Map<String,Object> getSnapshotJson(){return snapshotJson;}
 public boolean isEligible(){return "ELIGIBLE".equalsIgnoreCase(eligibilityStatus);}
}
