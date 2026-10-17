package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;

/** One monthly late-attendance condonation cycle for one PAYROLL ATTENDANCE PERIOD (26th previous month - 25th payroll month). State moves only through LateCondonationCycleService. */
@Entity
@Table(name = "late_condonation_cycles")
public class LateCondonationCycle {
    public enum Status { OPEN, SUBMITTED_TO_HR_ADMIN, RETURNED_TO_MAKER, READY_FOR_AUTHORITY, FORWARDED_TO_AUTHORITIES, PARTIALLY_DECIDED, DECISION_COMPLETE, CONDONATION_POSTED, CLOSED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "payroll_year", nullable = false, updatable = false) private int payrollYear;
    @Column(name = "payroll_month", nullable = false, updatable = false) private int payrollMonth;
    @Column(name = "period_start", nullable = false, updatable = false) private LocalDate periodStart;
    @Column(name = "period_end", nullable = false, updatable = false) private LocalDate periodEnd;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 32) private Status status = Status.OPEN;
    @Column(name = "opened_by_employee_id", nullable = false, updatable = false) private Long openedBy;
    @Column(name = "submitted_by_employee_id") private Long submittedBy;
    @Column(name = "submitted_at") private Instant submittedAt;
    @Column(name = "reviewed_by_employee_id") private Long reviewedBy;
    @Column(name = "reviewed_at") private Instant reviewedAt;
    @Column(name = "return_reason", length = 500) private String returnReason;
    @Column(name = "forwarded_by_employee_id") private Long forwardedBy;
    @Column(name = "forwarded_at") private Instant forwardedAt;
    @Column(name = "decision_completed_at") private Instant decisionCompletedAt;
    @Column(name = "compiled_by_employee_id") private Long compiledBy;
    @Column(name = "compiled_at") private Instant compiledAt;
    @Column(name = "posted_by_employee_id") private Long postedBy;
    @Column(name = "posted_at") private Instant postedAt;
    @Column(name = "closed_by_employee_id") private Long closedBy;
    @Column(name = "closed_at") private Instant closedAt;
    @Version @Column(name = "version", nullable = false) private long version;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false) private Instant updatedAt = Instant.now();

    protected LateCondonationCycle() { }
    public LateCondonationCycle(int year, int month, LocalDate start, LocalDate end, Long openedBy) {
        this.payrollYear = year; this.payrollMonth = month; this.periodStart = start; this.periodEnd = end; this.openedBy = openedBy;
    }

    public Long getId() { return id; }
    public int getPayrollYear() { return payrollYear; }
    public int getPayrollMonth() { return payrollMonth; }
    public LocalDate getPeriodStart() { return periodStart; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public Status getStatus() { return status; }
    public void setStatus(Status s) { status = s; updatedAt = Instant.now(); }
    public Long getOpenedBy() { return openedBy; }
    public Long getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void submitted(Long by) { submittedBy = by; submittedAt = Instant.now(); returnReason = null; }
    public Long getReviewedBy() { return reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void reviewed(Long by) { reviewedBy = by; reviewedAt = Instant.now(); }
    public String getReturnReason() { return returnReason; }
    public void setReturnReason(String r) { returnReason = r; }
    public Long getForwardedBy() { return forwardedBy; }
    public Instant getForwardedAt() { return forwardedAt; }
    public void forwarded(Long by) { forwardedBy = by; forwardedAt = Instant.now(); }
    public Instant getDecisionCompletedAt() { return decisionCompletedAt; }
    public void setDecisionCompletedAt(Instant t) { decisionCompletedAt = t; }
    public Long getCompiledBy() { return compiledBy; }
    public Instant getCompiledAt() { return compiledAt; }
    public void compiled(Long by) { compiledBy = by; compiledAt = Instant.now(); }
    public Long getPostedBy() { return postedBy; }
    public Instant getPostedAt() { return postedAt; }
    public void posted(Long by) { postedBy = by; postedAt = Instant.now(); }
    public Long getClosedBy() { return closedBy; }
    public Instant getClosedAt() { return closedAt; }
    public void closed(Long by) { closedBy = by; closedAt = Instant.now(); }
}
