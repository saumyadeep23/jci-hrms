package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;

@Entity @Table(name="leave_financial_events")
public class LeaveFinancialEvent {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="employee_id") private Employee employee;
 @Column(name="source_type",nullable=false) private String sourceType;
 @Column(name="source_id",nullable=false) private Long sourceId;
 @Column(name="event_kind",nullable=false) private String eventKind;
 @Column(nullable=false,precision=14,scale=2) private BigDecimal amount;
 @Column(name="effective_date",nullable=false) private LocalDate effectiveDate;
 @Column(name="payroll_cycle_year",nullable=false) private int payrollCycleYear;
 @Column(name="payroll_cycle_month",nullable=false) private int payrollCycleMonth;
 @Enumerated(EnumType.STRING) @Column(nullable=false) private LeaveFinancialEventStatus status=LeaveFinancialEventStatus.PENDING;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="payroll_run_id") private PayrollRun payrollRun;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="reversal_of_id") private LeaveFinancialEvent reversalOf;
 @Column(nullable=false,length=1000) private String reason;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="created_by") private Employee createdBy;
 @Column(name="created_at",insertable=false,updatable=false) private Instant createdAt;
 protected LeaveFinancialEvent(){}
 public LeaveFinancialEvent(Employee e,String st,Long sid,String kind,BigDecimal amount,LocalDate date,int year,int month,String reason,Employee actor){this.employee=e;this.sourceType=st;this.sourceId=sid;this.eventKind=kind;this.amount=amount;this.effectiveDate=date;this.payrollCycleYear=year;this.payrollCycleMonth=month;this.reason=reason;this.createdBy=actor;}
 public Long getId(){return id;} public BigDecimal getAmount(){return amount;} public LeaveFinancialEventStatus getStatus(){return status;} public PayrollRun getPayrollRun(){return payrollRun;}
 public Employee getEmployee(){return employee;} public String getSourceType(){return sourceType;} public Long getSourceId(){return sourceId;} public String getEventKind(){return eventKind;}
 public void ingestInto(PayrollRun run){this.payrollRun=run;this.status=LeaveFinancialEventStatus.INGESTED;}
 public void markDisbursed(){this.status=LeaveFinancialEventStatus.DISBURSED;}
 public void markReversed(){this.status=LeaveFinancialEventStatus.REVERSED;}
}
