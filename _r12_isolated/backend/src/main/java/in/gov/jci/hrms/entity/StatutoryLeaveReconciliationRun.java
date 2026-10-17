package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="statutory_leave_reconciliation_runs",uniqueConstraints=@UniqueConstraint(columnNames={"employee_id","leave_type_id","cycle_year","half_year"}))
public class StatutoryLeaveReconciliationRun {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id; @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="employee_id") private Employee employee; @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="leave_type_id") private LeaveType leaveType;
 @Column(name="cycle_year") private int cycleYear; @Column(name="half_year") private short halfYear; @Column(name="reconciled_at") private Instant reconciledAt=Instant.now(); @Column(name="merged_days") private BigDecimal mergedDays; @Column(name="lapsed_days") private BigDecimal lapsedDays; @OneToOne(fetch=FetchType.LAZY) @JoinColumn(name="ledger_entry_id") private LeaveLedgerEntry ledgerEntry;
 protected StatutoryLeaveReconciliationRun(){} public StatutoryLeaveReconciliationRun(LeaveBalance b,int y,short h,BigDecimal m,BigDecimal l,LeaveLedgerEntry e){employee=b.getEmployee();leaveType=b.getLeaveType();cycleYear=y;halfYear=h;mergedDays=m;lapsedDays=l;ledgerEntry=e;}
}
