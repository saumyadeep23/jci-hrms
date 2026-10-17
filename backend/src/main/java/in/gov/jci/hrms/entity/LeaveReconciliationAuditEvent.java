package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Append-only audit row of one governed reconciliation transition (the table rejects UPDATE and DELETE). */
@Entity @Table(name="leave_reconciliation_audit")
public class LeaveReconciliationAuditEvent {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="reconciliation_id",nullable=false) private Long reconciliationId;
 @Column(nullable=false) private String action;
 @Column(name="previous_status") private String previousStatus;
 @Column(name="new_status",nullable=false) private String newStatus;
 @Column(name="actor_employee_id") private Long actorEmployeeId;
 @Column(name="action_at",nullable=false) private Instant actionAt=Instant.now();
 @Column(name="certified_value",precision=8,scale=4) private BigDecimal certifiedValue;
 @Column(name="take_on_as_of_date") private LocalDate takeOnAsOfDate;
 private String reason;
 protected LeaveReconciliationAuditEvent() {}
 public LeaveReconciliationAuditEvent(Long reconciliationId,String action,LeaveReconciliationStatus previous,LeaveReconciliationStatus next,Long actorEmployeeId,BigDecimal certifiedValue,LocalDate takeOn,String reason){
  this.reconciliationId=reconciliationId; this.action=action; this.previousStatus=previous==null?null:previous.name(); this.newStatus=next.name();
  this.actorEmployeeId=actorEmployeeId; this.certifiedValue=certifiedValue; this.takeOnAsOfDate=takeOn; this.reason=reason;
 }
 public Long getId(){return id;} public Long getReconciliationId(){return reconciliationId;} public String getAction(){return action;}
 public String getPreviousStatus(){return previousStatus;} public String getNewStatus(){return newStatus;} public Long getActorEmployeeId(){return actorEmployeeId;}
 public Instant getActionAt(){return actionAt;} public BigDecimal getCertifiedValue(){return certifiedValue;} public LocalDate getTakeOnAsOfDate(){return takeOnAsOfDate;} public String getReason(){return reason;}
}
