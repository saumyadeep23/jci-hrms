package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.time.*;
@Entity @Table(name="statutory_leave_accrual_runs",uniqueConstraints=@UniqueConstraint(columnNames={"leave_type_id","cycle_year","half_year"}))
public class StatutoryLeaveAccrualRun {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="leave_type_id") private LeaveType leaveType;
 @Column(name="cycle_year") private int cycleYear; @Column(name="half_year") private short halfYear;
 @Column(name="effective_date") private LocalDate effectiveDate; @Column(nullable=false) private String status="RUNNING";
 @Column(name="started_at") private Instant startedAt=Instant.now(); @Column(name="completed_at") private Instant completedAt;
 @Column(name="posted_count") private int postedCount; @Column(name="skipped_count") private int skippedCount; @Column(name="failed_count") private int failedCount;
 protected StatutoryLeaveAccrualRun(){} public StatutoryLeaveAccrualRun(LeaveType t,int y,short h,LocalDate d){leaveType=t;cycleYear=y;halfYear=h;effectiveDate=d;}
 public Long getId(){return id;} public void posted(){postedCount++;} public void skipped(){skippedCount++;} public void failed(){failedCount++;}
 public void complete(){status=failedCount==0?"COMPLETED":"PARTIAL";completedAt=Instant.now();}
}
