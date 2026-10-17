package in.gov.jci.hrms.entity;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity @Table(name="workforce_separation_audit")
public class WorkforceSeparationAuditEntry {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="separation_request_id",nullable=false) private Long separationRequestId;
    @Column(nullable=false,length=30) private String action;
    @Column(nullable=false,length=100) private String actor;
    @Column(name="actor_role",nullable=false,length=100) private String actorRole;
    @Column(name="occurred_at",nullable=false) private Instant occurredAt;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=30) private WorkforceSeparationReason reason;
    @Column(name="effective_date",nullable=false) private LocalDate effectiveDate;
    @Column(name="evidence_reference",nullable=false,length=500) private String evidenceReference;
    @Column(name="correlation_key",nullable=false,length=100) private String correlationKey;
    @Column(name="employee_id",nullable=false) private Long employeeId;
    @Column(name="post_id",nullable=false) private Long postId;
    @Column(name="before_snapshot",columnDefinition="TEXT") private String beforeSnapshot;
    @Column(name="after_snapshot",columnDefinition="TEXT") private String afterSnapshot;

    protected WorkforceSeparationAuditEntry() {}

    public WorkforceSeparationAuditEntry(Long separationRequestId, String action, String actor, String actorRole,
            WorkforceSeparationReason reason, LocalDate effectiveDate, String evidenceReference, String correlationKey,
            Long employeeId, Long postId, String beforeSnapshot, String afterSnapshot) {
        this.separationRequestId=separationRequestId; this.action=action; this.actor=actor; this.actorRole=actorRole;
        this.occurredAt=Instant.now(); this.reason=reason; this.effectiveDate=effectiveDate;
        this.evidenceReference=evidenceReference; this.correlationKey=correlationKey;
        this.employeeId=employeeId; this.postId=postId; this.beforeSnapshot=beforeSnapshot; this.afterSnapshot=afterSnapshot;
    }

    public Long getId(){return id;}
    public Long getSeparationRequestId(){return separationRequestId;}
    public String getAction(){return action;}
    public String getActor(){return actor;}
    public String getActorRole(){return actorRole;}
    public Instant getOccurredAt(){return occurredAt;}
    public WorkforceSeparationReason getReason(){return reason;}
    public LocalDate getEffectiveDate(){return effectiveDate;}
    public String getEvidenceReference(){return evidenceReference;}
    public String getCorrelationKey(){return correlationKey;}
    public Long getEmployeeId(){return employeeId;}
    public Long getPostId(){return postId;}
    public String getBeforeSnapshot(){return beforeSnapshot;}
    public String getAfterSnapshot(){return afterSnapshot;}
}
