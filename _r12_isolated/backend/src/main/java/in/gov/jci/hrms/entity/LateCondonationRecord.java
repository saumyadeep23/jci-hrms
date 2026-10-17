package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One system-generated automatic late-attendance penalty as a monthly condonation case. It only LINKS the immutable original debit; it never recalculates or alters it. */
@Entity
@Table(name = "late_condonation_records")
public class LateCondonationRecord {
    public enum Status { PREPARED, PENDING_DECISION, APPROVED_FOR_CONDONATION, PENALTY_RETAINED, RETURNED_FOR_CLARIFICATION, CLARIFICATION_PROVIDED, POSTED, NOT_POSTED_ALREADY_REVERSED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "cycle_id", nullable = false, updatable = false) private Long cycleId;
    @Column(name = "penalty_ledger_entry_id", nullable = false, updatable = false) private Long penaltyLedgerEntryId;
    @Column(name = "daily_attendance_id", nullable = false, updatable = false) private Long dailyAttendanceId;
    @Column(name = "employee_id", nullable = false, updatable = false) private Long employeeId;
    @Column(name = "attendance_date", nullable = false, updatable = false) private LocalDate attendanceDate;
    @Column(name = "leave_type_code", nullable = false, updatable = false) private String leaveTypeCode;
    @Column(name = "penalty_days", nullable = false, updatable = false) private BigDecimal penaltyDays;
    @Column(name = "late_instance", nullable = false, updatable = false) private int lateInstance;
    @Column(name = "snap_designation", updatable = false) private String snapDesignation;
    @Column(name = "snap_department", updatable = false) private String snapDepartment;
    @Column(name = "snap_posting", updatable = false) private String snapPosting;
    @Column(name = "snap_region", updatable = false) private String snapRegion;
    @Column(name = "requires_payroll_correction", nullable = false, updatable = false) private boolean requiresPayrollCorrection;
    @Column(name = "prep_remarks", length = 500) private String prepRemarks;
    @Column(name = "prep_flagged", nullable = false) private boolean prepFlagged;
    @Column(name = "prepared_by_employee_id") private Long preparedBy;
    @Column(name = "prepared_at") private Instant preparedAt;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 40) private Status status = Status.PREPARED;
    @Column(name = "batch_id") private Long batchId;
    @Column(name = "decided_by_employee_id") private Long decidedBy;
    @Column(name = "decided_at") private Instant decidedAt;
    @Column(name = "decision_remark", length = 500) private String decisionRemark;
    @Column(name = "clarification_response", length = 500) private String clarificationResponse;
    @Column(name = "clarified_by_employee_id") private Long clarifiedBy;
    @Column(name = "clarified_at") private Instant clarifiedAt;
    @Column(name = "posted_by_employee_id") private Long postedBy;
    @Column(name = "posted_at") private Instant postedAt;
    @Column(name = "reversal_ledger_entry_id") private Long reversalLedgerEntryId;
    @Version @Column(name = "version", nullable = false) private long version;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected LateCondonationRecord() { }
    public LateCondonationRecord(Long cycleId, LeaveLedgerEntry debit, DailyAttendance day, int lateInstance, boolean lwp) {
        Employee e = debit.getEmployee();
        this.cycleId = cycleId; this.penaltyLedgerEntryId = debit.getId(); this.dailyAttendanceId = day.getId(); this.employeeId = e.getId(); this.attendanceDate = day.getAttendanceDate();
        this.leaveTypeCode = debit.getLeaveType().getCode(); this.penaltyDays = debit.getDeltaDays().abs(); this.lateInstance = lateInstance; this.requiresPayrollCorrection = lwp;
        this.snapDesignation = e.getDesignation() == null ? null : e.getDesignation().getTitle();
        this.snapDepartment = e.getDepartment() == null ? null : e.getDepartment().getName();
        if (e.getDepartmentalPurchaseCentre() != null) {
            this.snapPosting = e.getDepartmentalPurchaseCentre().getName();
            this.snapRegion = e.getDepartmentalPurchaseCentre().getRegionalOffice() == null ? null : e.getDepartmentalPurchaseCentre().getRegionalOffice().getName();
        } else if (e.getRegionalOffice() != null) {
            this.snapPosting = e.getRegionalOffice().getName(); this.snapRegion = e.getRegionalOffice().getName();
        }
    }

    public Long getId() { return id; }
    public Long getCycleId() { return cycleId; }
    public Long getPenaltyLedgerEntryId() { return penaltyLedgerEntryId; }
    public Long getDailyAttendanceId() { return dailyAttendanceId; }
    public Long getEmployeeId() { return employeeId; }
    public LocalDate getAttendanceDate() { return attendanceDate; }
    public String getLeaveTypeCode() { return leaveTypeCode; }
    public BigDecimal getPenaltyDays() { return penaltyDays; }
    public int getLateInstance() { return lateInstance; }
    public String getSnapDesignation() { return snapDesignation; }
    public String getSnapDepartment() { return snapDepartment; }
    public String getSnapPosting() { return snapPosting; }
    public String getSnapRegion() { return snapRegion; }
    public boolean isRequiresPayrollCorrection() { return requiresPayrollCorrection; }
    public String getPrepRemarks() { return prepRemarks; }
    public boolean isPrepFlagged() { return prepFlagged; }
    public void prepare(String remarks, boolean flagged, Long by) { prepRemarks = remarks; prepFlagged = flagged; preparedBy = by; preparedAt = Instant.now(); }
    public Long getPreparedBy() { return preparedBy; }
    public Status getStatus() { return status; }
    public void setStatus(Status s) { status = s; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long b) { batchId = b; }
    public Long getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionRemark() { return decisionRemark; }
    public void decide(Status s, Long by, String remark) { status = s; decidedBy = by; decidedAt = Instant.now(); decisionRemark = remark; }
    public String getClarificationResponse() { return clarificationResponse; }
    public void clarify(String response, Long by) { clarificationResponse = response; clarifiedBy = by; clarifiedAt = Instant.now(); status = Status.CLARIFICATION_PROVIDED; }
    public Long getPostedBy() { return postedBy; }
    public Instant getPostedAt() { return postedAt; }
    public Long getReversalLedgerEntryId() { return reversalLedgerEntryId; }
    public void posted(Long by, Long reversalId) { status = Status.POSTED; postedBy = by; postedAt = Instant.now(); reversalLedgerEntryId = reversalId; }
}
