package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Link Officer: temporary work-continuity officer for an employee on leave of more than 3 days. NOT part of the sanction/forwarding route and never
 * a substitute authority. Content is immutable (DB trigger); a change of officer or period is a new row that supersedes the old one.
 */
@Entity @Table(name = "leave_link_officer_assignments")
public class LeaveLinkOfficerAssignment {
    public enum Status { ACTIVE, REVALIDATION_REQUIRED, SUPERSEDED, CANCELLED }
    public enum Intimation { PENDING, SENT, FAILED, NO_ADDRESS }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "leave_application_id", updatable = false) private LeaveApplication leaveApplication;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "link_officer_employee_id", updatable = false) private Employee linkOfficer;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "selected_by_employee_id", updatable = false) private Employee selectedBy;
    @Column(name = "effective_from", nullable = false, updatable = false) private LocalDate effectiveFrom;
    @Column(name = "effective_to", nullable = false, updatable = false) private LocalDate effectiveTo;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status = Status.ACTIVE;
    @Column(name = "selection_remarks", updatable = false) private String selectionRemarks;
    @Column(name = "warnings_accepted", nullable = false, updatable = false) private boolean warningsAccepted;
    @Column(name = "conflict_summary", updatable = false) private String conflictSummary;
    @Enumerated(EnumType.STRING) @Column(name = "intimation_status", nullable = false) private Intimation intimationStatus = Intimation.PENDING;
    @Column(name = "intimated_at") private Instant intimatedAt;
    @Column(name = "acknowledged_at") private Instant acknowledgedAt;
    @Column(name = "acknowledgement_remarks") private String acknowledgementRemarks;
    @Column(name = "supersedes_id", updatable = false) private Long supersedesId;
    @Column(name = "superseded_by_id") private Long supersededById;
    @Column(name = "ended_at") private Instant endedAt;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "ended_by_employee_id") private Employee endedBy;
    @Column(name = "end_reason") private String endReason;
    @Column(name = "created_at", insertable = false, updatable = false) private Instant createdAt;

    protected LeaveLinkOfficerAssignment() {}
    public LeaveLinkOfficerAssignment(LeaveApplication leave, Employee linkOfficer, Employee selectedBy, LocalDate from, LocalDate to, String remarks,
                                      boolean warningsAccepted, String conflictSummary, Long supersedesId) {
        this.leaveApplication = leave; this.linkOfficer = linkOfficer; this.selectedBy = selectedBy; this.effectiveFrom = from; this.effectiveTo = to;
        this.selectionRemarks = remarks; this.warningsAccepted = warningsAccepted; this.conflictSummary = conflictSummary; this.supersedesId = supersedesId;
    }
    public Long getId() { return id; } public LeaveApplication getLeaveApplication() { return leaveApplication; } public Employee getLinkOfficer() { return linkOfficer; }
    public Employee getSelectedBy() { return selectedBy; } public LocalDate getEffectiveFrom() { return effectiveFrom; } public LocalDate getEffectiveTo() { return effectiveTo; }
    public Status getStatus() { return status; } public Intimation getIntimationStatus() { return intimationStatus; } public Instant getIntimatedAt() { return intimatedAt; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; } public String getConflictSummary() { return conflictSummary; } public Long getSupersedesId() { return supersedesId; }
    public Long getSupersededById() { return supersededById; } public String getEndReason() { return endReason; } public Instant getEndedAt() { return endedAt; }
    public boolean isLive() { return status == Status.ACTIVE || status == Status.REVALIDATION_REQUIRED; }
    public void intimated(Intimation result) { intimationStatus = result; if (result == Intimation.SENT) intimatedAt = Instant.now(); }
    public void acknowledge(String remarks) { acknowledgedAt = Instant.now(); acknowledgementRemarks = remarks; }
    public void carryAcknowledgement(LeaveLinkOfficerAssignment from) { acknowledgedAt = from.acknowledgedAt; acknowledgementRemarks = from.acknowledgementRemarks; }
    public void supersede(Employee by, String reason) { status = Status.SUPERSEDED; endedAt = Instant.now(); endedBy = by; endReason = reason; }
    public void linkSuccessor(Long id) { supersededById = id; }
    public void cancel(Employee by, String reason) { status = Status.CANCELLED; endedAt = Instant.now(); endedBy = by; endReason = reason; }
    public void requireRevalidation(String reason) { status = Status.REVALIDATION_REQUIRED; endReason = reason; }
}
