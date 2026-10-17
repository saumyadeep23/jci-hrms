package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.math.BigDecimal; import java.time.*;
@Entity @Table(name="commuted_leave_clawbacks")
public class CommutedLeaveClawback {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @OneToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="leave_application_id") private LeaveApplication application;
 @Enumerated(EnumType.STRING) @Column(name="cessation_type",nullable=false) private CommutedCessationType cessationType;
 @Column(name="cessation_date",nullable=false) private LocalDate cessationDate;
 @Column(name="resumed_duty",nullable=false) private boolean resumedDuty;
 @Enumerated(EnumType.STRING) @Column(name="exception_type") private CommutedClawbackException exceptionType;
 @Column(name="exception_reference") private String exceptionReference;
 @Column(name="excess_salary_amount",nullable=false) private BigDecimal excessSalaryAmount;
 @OneToOne(fetch=FetchType.LAZY) @JoinColumn(name="financial_event_id") private LeaveFinancialEvent financialEvent;
 @OneToOne(fetch=FetchType.LAZY) @JoinColumn(name="correction_ledger_entry_id") private LeaveLedgerEntry correctionLedgerEntry;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="processed_by") private Employee processedBy;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="approved_by") private Employee approvedBy;
 protected CommutedLeaveClawback(){}
 public CommutedLeaveClawback(LeaveApplication a,CommutedCessationType type,LocalDate date,boolean resumed,CommutedClawbackException ex,String ref,BigDecimal amount,Employee actor,Employee approver){application=a;cessationType=type;cessationDate=date;resumedDuty=resumed;exceptionType=ex;exceptionReference=ref;excessSalaryAmount=amount;processedBy=actor;approvedBy=approver;}
 public Long getId(){return id;} public void setFinancialEvent(LeaveFinancialEvent e){financialEvent=e;} public void setCorrectionLedgerEntry(LeaveLedgerEntry e){correctionLedgerEntry=e;} public LeaveFinancialEvent getFinancialEvent(){return financialEvent;}
}
