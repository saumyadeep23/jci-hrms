package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="statutory_leave_accrual_results",uniqueConstraints=@UniqueConstraint(columnNames={"employee_id","leave_type_id","cycle_year","half_year"}))
public class StatutoryLeaveAccrualResult {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="run_id") private StatutoryLeaveAccrualRun run;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="employee_id") private Employee employee;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="leave_type_id") private LeaveType leaveType;
 @Column(name="cycle_year") private int cycleYear; @Column(name="half_year") private short halfYear; @Column(nullable=false) private String status;
 @Column(name="gross_credit") private BigDecimal grossCredit; @Column(name="reduction_days") private BigDecimal reductionDays; @Column(name="net_credit") private BigDecimal netCredit;
 @OneToOne(fetch=FetchType.LAZY) @JoinColumn(name="ledger_entry_id") private LeaveLedgerEntry ledgerEntry; @Column(name="created_at") private Instant createdAt=Instant.now();
 protected StatutoryLeaveAccrualResult(){} public StatutoryLeaveAccrualResult(StatutoryLeaveAccrualRun r,Employee e,LeaveType t,int y,short h,BigDecimal g,BigDecimal red,BigDecimal net){run=r;employee=e;leaveType=t;cycleYear=y;halfYear=h;status="POSTED";grossCredit=g;reductionDays=red;netCredit=net;}
 public void setLedgerEntry(LeaveLedgerEntry e){ledgerEntry=e;}
}
