package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A condonation request (employee / authorised actor, decided by a competent authority) or an administrative correction (posted directly by an
 * authorised HR actor) of one automatic late-attendance leave penalty. The row never changes the original debit; approval produces exactly one linked,
 * immutable reversal ledger entry (reversalLedgerEntry). Content is frozen by the database (trg_lpr_protect); only the single PENDING -> decided move is allowed.
 */
@Entity
@Table(name = "late_penalty_reversal_requests")
public class LatePenaltyReversalRequest {
    public enum Type { CONDONATION, ADMIN_CORRECTION }
    public enum Status { PENDING, APPROVED, REJECTED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Enumerated(EnumType.STRING) @Column(name = "request_type", nullable = false, length = 20, updatable = false) private Type requestType;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "employee_id", nullable = false, updatable = false) private Employee employee;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "daily_attendance_id", nullable = false, updatable = false) private DailyAttendance dailyAttendance;
    @Column(name = "attendance_date", nullable = false, updatable = false) private LocalDate attendanceDate;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "original_ledger_entry_id", nullable = false, updatable = false) private LeaveLedgerEntry originalLedgerEntry;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 12) private Status status = Status.PENDING;
    @Column(name = "reason", nullable = false, length = 500, updatable = false) private String reason;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "requested_by_employee_id", nullable = false, updatable = false) private Employee requestedBy;
    @Column(name = "requested_at", nullable = false, updatable = false) private Instant requestedAt = Instant.now();
    @Column(name = "window_days_applied", updatable = false) private Integer windowDaysApplied;
    @Column(name = "window_deadline", updatable = false) private LocalDate windowDeadline;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "designated_approver_id", updatable = false) private Employee designatedApprover;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "decided_by_employee_id") private Employee decidedBy;
    @Column(name = "decided_at") private Instant decidedAt;
    @Column(name = "decision_remarks", length = 500) private String decisionRemarks;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "reversal_ledger_entry_id") private LeaveLedgerEntry reversalLedgerEntry;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected LatePenaltyReversalRequest() { }

    public LatePenaltyReversalRequest(Type type, DailyAttendance attendance, LeaveLedgerEntry originalDebit, String reason, Employee requestedBy) {
        this.requestType = type; this.employee = attendance.getEmployee(); this.dailyAttendance = attendance; this.attendanceDate = attendance.getAttendanceDate();
        this.originalLedgerEntry = originalDebit; this.reason = reason; this.requestedBy = requestedBy;
    }

    public Long getId() { return id; }
    public Type getRequestType() { return requestType; }
    public Employee getEmployee() { return employee; }
    public DailyAttendance getDailyAttendance() { return dailyAttendance; }
    public LocalDate getAttendanceDate() { return attendanceDate; }
    public LeaveLedgerEntry getOriginalLedgerEntry() { return originalLedgerEntry; }
    public Status getStatus() { return status; }
    public String getReason() { return reason; }
    public Employee getRequestedBy() { return requestedBy; }
    public Instant getRequestedAt() { return requestedAt; }
    public Integer getWindowDaysApplied() { return windowDaysApplied; }
    public LocalDate getWindowDeadline() { return windowDeadline; }
    public void setWindow(int days, LocalDate deadline) { windowDaysApplied = days; windowDeadline = deadline; }
    public Employee getDesignatedApprover() { return designatedApprover; }
    public void setDesignatedApprover(Employee value) { designatedApprover = value; }
    public Employee getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionRemarks() { return decisionRemarks; }
    public LeaveLedgerEntry getReversalLedgerEntry() { return reversalLedgerEntry; }

    public void approve(Employee by, String remarks, LeaveLedgerEntry reversal) {
        status = Status.APPROVED; decidedBy = by; decidedAt = Instant.now(); decisionRemarks = remarks; reversalLedgerEntry = reversal;
    }
    public void reject(Employee by, String remarks) { status = Status.REJECTED; decidedBy = by; decidedAt = Instant.now(); decisionRemarks = remarks; }
}
