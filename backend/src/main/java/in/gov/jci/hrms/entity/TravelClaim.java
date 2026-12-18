package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * TA/DA guided-submission claim (TA1 of the "TA/DA &amp; LTC Claims" workflow).
 *
 * <p>May reference an approved native TourRequest through tourRequestId. Native sanction
 * details are copied when the claim draft is created and preserved thereafter. Legacy/manual
 * claims continue to capture an external approval reference and supporting evidence.
 *
 * <p>{@code tourStartDate}/{@code tourEndDate} are the approved-tour-period bounds that the
 * Journey Event Log and Overnight Stay Intimation registers validate against. {@code fromStation}/
 * {@code toStation}/{@code travelMode} are a derived summary kept in sync from the journey legs,
 * mirroring {@link LtcApplication}'s journeyFrom/journeyTo/journeyMode summary fields.
 *
 * <p>claim_ref uniqueness and submit_idempotency_key uniqueness are enforced by unique
 * constraints in the Flyway migration (V209).
 */
@Entity
@Table(name = "travel_claims")
@EntityListeners(AuditableEntityListener.class)
public class TravelClaim implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tour_request_id")
    private Long tourRequestId;
    public Long getTourRequestId() { return tourRequestId; }
    public void setTourRequestId(Long value) { tourRequestId = value; }

    @Column(name = "claim_ref", length = 60)
    private String claimRef;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "employee_code", nullable = false, length = 20)
    private String employeeCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TravelClaimStatus status = TravelClaimStatus.DRAFT;

    @Column(name = "prior_approval_reference", length = 100)
    private String priorApprovalReference;

    @Column(name = "prior_approval_date")
    private LocalDate priorApprovalDate;

    @Column(name = "purpose")
    private String purpose;

    @Column(name = "approval_particulars")
    private String approvalParticulars;

    @Column(name = "tour_start_date")
    private LocalDate tourStartDate;

    @Column(name = "tour_end_date")
    private LocalDate tourEndDate;

    /** Approval-backed tour classification. Legacy journey-leg values are retained only as history. */
    @Column(name = "tour_nature", length = 20)
    private String tourNature;

    /** Derived summary, synced from journey legs; "MULTI_MODAL" when legs use more than one mode. */
    @Column(name = "travel_mode", length = 30)
    private String travelMode;

    @Column(name = "from_station", length = 300)
    private String fromStation;

    @Column(name = "to_station", length = 300)
    private String toStation;

    @Column(name = "advance_received", precision = 12, scale = 2)
    private BigDecimal advanceReceived;

    @Column(name = "claim_remarks")
    private String claimRemarks;

    @Column(name = "submit_idempotency_key")
    private String submitIdempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "submitted_at")
    private Instant submittedAt;

    // ---- TA4: HR Bill Receipt and Verification (V217) - orthogonal physical-document custody,
    // never a substitute for the workflow status above. ----

    @Enumerated(EnumType.STRING)
    @Column(name = "physical_bill_status", nullable = false, length = 20)
    private TravelClaimPhysicalBillStatus physicalBillStatus = TravelClaimPhysicalBillStatus.PENDING;

    @Column(name = "physical_bill_status_at")
    private Instant physicalBillStatusAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "physical_bill_status_by_employee_id")
    private Employee physicalBillStatusByEmployee;

    @Column(name = "physical_bill_remarks")
    private String physicalBillRemarks;

    @Column(name = "physical_bill_check_completed_at")
    private Instant physicalBillCheckCompletedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "physical_bill_check_completed_by_employee_id")
    private Employee physicalBillCheckCompletedByEmployee;

    // ---- TA5: Finance Bill Examination, Approval, and Payment Recording (V219) - orthogonal to
    // the workflow status above, exactly as the TA4 block above is. Only setStatus(FINANCIALLY_APPROVED)
    // itself is a real workflow transition; everything else here is Finance's own bookkeeping. ----

    @Enumerated(EnumType.STRING)
    @Column(name = "finance_bill_status", nullable = false, length = 20)
    private TravelClaimFinanceBillStatus financeBillStatus = TravelClaimFinanceBillStatus.PENDING_EXAMINATION;

    @Column(name = "finance_bill_status_at")
    private Instant financeBillStatusAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "finance_bill_status_by_employee_id")
    private Employee financeBillStatusByEmployee;

    /** Latest examination note only - the full history of every note is in travel_claim_actions. */
    @Column(name = "finance_examination_note")
    private String financeExaminationNote;

    /** Latest return-to-HR reason only - preserved (never cleared) across a subsequent re-forward/re-examination. */
    @Column(name = "finance_return_reason")
    private String financeReturnReason;

    @Column(name = "finance_approved_net_claim", precision = 14, scale = 2)
    private BigDecimal financeApprovedNetClaim;

    @Column(name = "finance_deduction_amount", precision = 14, scale = 2)
    private BigDecimal financeDeductionAmount;

    @Column(name = "finance_deduction_reason")
    private String financeDeductionReason;

    @Column(name = "finance_net_payable_amount", precision = 14, scale = 2)
    private BigDecimal financeNetPayableAmount;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public TravelClaim() {}

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "hr_assessment", columnDefinition = "jsonb")
    private String hrAssessment;

    public String getHrAssessment() { return hrAssessment; }
    public void setHrAssessment(String value) { this.hrAssessment = value; }

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "finance_sanction_detail", columnDefinition = "jsonb")
    private String financeSanctionDetail;
    public String getFinanceSanctionDetail() { return financeSanctionDetail; }
    public void setFinanceSanctionDetail(String value) { financeSanctionDetail = value; }

    public Long getId() { return id; }

    public String getClaimRef() { return claimRef; }
    public void setClaimRef(String claimRef) { this.claimRef = claimRef; }

    public Employee getEmployee() { return employee; }
    public void setEmployee(Employee employee) { this.employee = employee; }

    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }

    public TravelClaimStatus getStatus() { return status; }
    public void setStatus(TravelClaimStatus status) { this.status = status; }

    public String getPriorApprovalReference() { return priorApprovalReference; }
    public void setPriorApprovalReference(String priorApprovalReference) { this.priorApprovalReference = priorApprovalReference; }

    public LocalDate getPriorApprovalDate() { return priorApprovalDate; }
    public void setPriorApprovalDate(LocalDate priorApprovalDate) { this.priorApprovalDate = priorApprovalDate; }

    public String getPurpose() { return purpose; }
    public void setPurpose(String purpose) { this.purpose = purpose; }

    public String getApprovalParticulars() { return approvalParticulars; }
    public void setApprovalParticulars(String approvalParticulars) { this.approvalParticulars = approvalParticulars; }

    public LocalDate getTourStartDate() { return tourStartDate; }
    public void setTourStartDate(LocalDate tourStartDate) { this.tourStartDate = tourStartDate; }

    public LocalDate getTourEndDate() { return tourEndDate; }
    public void setTourEndDate(LocalDate tourEndDate) { this.tourEndDate = tourEndDate; }

    public String getTourNature() { return tourNature; }
    public void setTourNature(String tourNature) { this.tourNature = tourNature; }

    public String getTravelMode() { return travelMode; }
    public void setTravelMode(String travelMode) { this.travelMode = travelMode; }

    public String getFromStation() { return fromStation; }
    public void setFromStation(String fromStation) { this.fromStation = fromStation; }

    public String getToStation() { return toStation; }
    public void setToStation(String toStation) { this.toStation = toStation; }

    public BigDecimal getAdvanceReceived() { return advanceReceived; }
    public void setAdvanceReceived(BigDecimal advanceReceived) { this.advanceReceived = advanceReceived; }

    public String getClaimRemarks() { return claimRemarks; }
    public void setClaimRemarks(String claimRemarks) { this.claimRemarks = claimRemarks; }

    public String getSubmitIdempotencyKey() { return submitIdempotencyKey; }
    public void setSubmitIdempotencyKey(String submitIdempotencyKey) { this.submitIdempotencyKey = submitIdempotencyKey; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }

    public TravelClaimPhysicalBillStatus getPhysicalBillStatus() { return physicalBillStatus; }
    public void setPhysicalBillStatus(TravelClaimPhysicalBillStatus physicalBillStatus) { this.physicalBillStatus = physicalBillStatus; }

    public Instant getPhysicalBillStatusAt() { return physicalBillStatusAt; }
    public void setPhysicalBillStatusAt(Instant physicalBillStatusAt) { this.physicalBillStatusAt = physicalBillStatusAt; }

    public Employee getPhysicalBillStatusByEmployee() { return physicalBillStatusByEmployee; }
    public void setPhysicalBillStatusByEmployee(Employee physicalBillStatusByEmployee) { this.physicalBillStatusByEmployee = physicalBillStatusByEmployee; }

    public String getPhysicalBillRemarks() { return physicalBillRemarks; }
    public void setPhysicalBillRemarks(String physicalBillRemarks) { this.physicalBillRemarks = physicalBillRemarks; }

    public Instant getPhysicalBillCheckCompletedAt() { return physicalBillCheckCompletedAt; }
    public void setPhysicalBillCheckCompletedAt(Instant physicalBillCheckCompletedAt) { this.physicalBillCheckCompletedAt = physicalBillCheckCompletedAt; }

    public Employee getPhysicalBillCheckCompletedByEmployee() { return physicalBillCheckCompletedByEmployee; }
    public void setPhysicalBillCheckCompletedByEmployee(Employee physicalBillCheckCompletedByEmployee) { this.physicalBillCheckCompletedByEmployee = physicalBillCheckCompletedByEmployee; }

    public TravelClaimFinanceBillStatus getFinanceBillStatus() { return financeBillStatus; }
    public void setFinanceBillStatus(TravelClaimFinanceBillStatus financeBillStatus) { this.financeBillStatus = financeBillStatus; }

    public Instant getFinanceBillStatusAt() { return financeBillStatusAt; }
    public void setFinanceBillStatusAt(Instant financeBillStatusAt) { this.financeBillStatusAt = financeBillStatusAt; }

    public Employee getFinanceBillStatusByEmployee() { return financeBillStatusByEmployee; }
    public void setFinanceBillStatusByEmployee(Employee financeBillStatusByEmployee) { this.financeBillStatusByEmployee = financeBillStatusByEmployee; }

    public String getFinanceExaminationNote() { return financeExaminationNote; }
    public void setFinanceExaminationNote(String financeExaminationNote) { this.financeExaminationNote = financeExaminationNote; }

    public String getFinanceReturnReason() { return financeReturnReason; }
    public void setFinanceReturnReason(String financeReturnReason) { this.financeReturnReason = financeReturnReason; }

    public BigDecimal getFinanceApprovedNetClaim() { return financeApprovedNetClaim; }
    public void setFinanceApprovedNetClaim(BigDecimal financeApprovedNetClaim) { this.financeApprovedNetClaim = financeApprovedNetClaim; }

    public BigDecimal getFinanceDeductionAmount() { return financeDeductionAmount; }
    public void setFinanceDeductionAmount(BigDecimal financeDeductionAmount) { this.financeDeductionAmount = financeDeductionAmount; }

    public String getFinanceDeductionReason() { return financeDeductionReason; }
    public void setFinanceDeductionReason(String financeDeductionReason) { this.financeDeductionReason = financeDeductionReason; }

    public BigDecimal getFinanceNetPayableAmount() { return financeNetPayableAmount; }
    public void setFinanceNetPayableAmount(BigDecimal financeNetPayableAmount) { this.financeNetPayableAmount = financeNetPayableAmount; }

    public Long getVersion() { return version; }

    @Override
    public String auditEntityName() { return "TravelClaim"; }

    @Override
    public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("claimRef", claimRef);
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("status", status);
        snapshot.put("priorApprovalReference", priorApprovalReference);
        snapshot.put("priorApprovalDate", priorApprovalDate);
        snapshot.put("tourStartDate", tourStartDate);
        snapshot.put("tourEndDate", tourEndDate);
        snapshot.put("advanceReceived", advanceReceived);
        snapshot.put("physicalBillStatus", physicalBillStatus);
        snapshot.put("financeBillStatus", financeBillStatus);
        snapshot.put("financeApprovedNetClaim", financeApprovedNetClaim);
        snapshot.put("financeNetPayableAmount", financeNetPayableAmount);
        return snapshot;
    }
}
