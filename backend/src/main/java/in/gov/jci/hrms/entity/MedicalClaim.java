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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * claim_number uniqueness is enforced by a partial unique index
 * (WHERE deleted_at IS NULL) in the Flyway migration. total_allowed_amount
 * stays null until MedicalClaimService.verifyByHr() sets it.
 */
@Entity
@Table(name = "medical_claims")
@SQLRestriction("deleted_at IS NULL")
@EntityListeners(AuditableEntityListener.class)
public class MedicalClaim implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "claim_number", nullable = false, length = 50)
    private String claimNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dependent_id")
    private EmployeeDependent dependent;

    @Column(name = "total_claimed_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalClaimedAmount = BigDecimal.ZERO;

    @Column(name = "total_allowed_amount", precision = 12, scale = 2)
    private BigDecimal totalAllowedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReimbursementClaimStatus status = ReimbursementClaimStatus.DRAFT;

    @Column(name = "submission_date")
    private LocalDate submissionDate;

    @Column(name = "verified_by", length = 150)
    private String verifiedBy;

    @Column(name = "approved_by_finance", length = 150)
    private String approvedByFinance;

    /** Set once a ClaimSupplementaryBill has been created, OR once PayrollBatchComputationService has swept this claim into a batch (Employee Claims & Bill Workspace) - the duplicate-payment guard. */
    @Column(name = "picked_up_for_payment", nullable = false)
    private boolean pickedUpForPayment = false;

    /** Null until HR Bill decides (Employee Claims & Bill Workspace); SALARY_BATCH only ever set for an ACTIVE employee. */
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_channel", length = 30)
    private PaymentChannel paymentChannel;

    /** Set only for the SALARY_BATCH channel, once actually swept into a batch - mirrors EmployeeCeaClaim.payrollBatch. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payroll_batch_id")
    private PayrollBatch payrollBatch;

    /** MED-3: free-text description of the illness/treatment episode this claim covers. */
    @Column(name = "treatment_description", columnDefinition = "TEXT")
    private String treatmentDescription;

    @Column(name = "illness_location", length = 200)
    private String illnessLocation;

    @Column(name = "treatment_start_date")
    private LocalDate treatmentStartDate;

    @Column(name = "treatment_completion_date")
    private LocalDate treatmentCompletionDate;

    @Column(name = "continuing_treatment", nullable = false)
    private boolean continuingTreatment = false;

    /** MED-3: latest frozen {@code MedicalClaimSubmission.version}; 0 until the first submit(). */
    @Column(name = "current_version", nullable = false)
    private int currentVersion = 0;

    /** MED-7: true only when the current Finance sanction has BOTH a Director Finance concurrence
     * and a Managing Director approval recorded for it; reset to false on every resubmission or
     * re-sanction (a material revision). The one gate every payment route must check. */
    @Column(name = "payment_ready_from_authority_gate", nullable = false)
    private boolean paymentReadyFromAuthorityGate = false;

    // ---- MED-5: Bill Section physical-document custody checkpoint, independent of status ----

    @Enumerated(EnumType.STRING)
    @Column(name = "physical_bill_status", nullable = false, length = 20)
    private MedicalPhysicalBillStatus physicalBillStatus = MedicalPhysicalBillStatus.PENDING;

    @Column(name = "physical_bill_status_at")
    private Instant physicalBillStatusAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "physical_bill_status_by_employee_id")
    private Employee physicalBillStatusByEmployee;

    @Column(name = "physical_bill_remarks", columnDefinition = "TEXT")
    private String physicalBillRemarks;

    @Column(name = "physical_bill_check_completed_at")
    private Instant physicalBillCheckCompletedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "physical_bill_check_completed_by_employee_id")
    private Employee physicalBillCheckCompletedByEmployee;

    // ---- MED-6: Finance examination checkpoint, independent of status ----

    @Enumerated(EnumType.STRING)
    @Column(name = "finance_bill_status", nullable = false, length = 30)
    private MedicalFinanceBillStatus financeBillStatus = MedicalFinanceBillStatus.PENDING_EXAMINATION;

    @Column(name = "finance_bill_status_at")
    private Instant financeBillStatusAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "finance_bill_status_by_employee_id")
    private Employee financeBillStatusByEmployee;

    @Column(name = "finance_examination_note", columnDefinition = "TEXT")
    private String financeExaminationNote;

    @Column(name = "finance_return_reason", columnDefinition = "TEXT")
    private String financeReturnReason;

    // ---- MED-8: monthly approval cutoff cycle (set only once the MED-7 gate is satisfied) ----

    @Column(name = "cutoff_cycle_year")
    private Integer cutoffCycleYear;

    @Column(name = "cutoff_cycle_month")
    private Integer cutoffCycleMonth;

    // ---- MED-12A: document-to-draft generation preparation checkpoint ----

    @Enumerated(EnumType.STRING)
    @Column(name = "draft_preparation_status", nullable = false, length = 30)
    private MedicalDraftPreparationStatus draftPreparationStatus = MedicalDraftPreparationStatus.DOCUMENT_INTAKE;

    @Column(name = "manual_prep_acknowledged_at")
    private Instant manualPrepAcknowledgedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "manual_prep_acknowledged_by_employee_id")
    private Employee manualPrepAcknowledgedByEmployee;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected MedicalClaim() {
    }

    public MedicalClaim(String claimNumber, Employee employee, EmployeeDependent dependent) {
        this.claimNumber = claimNumber;
        this.employee = employee;
        this.dependent = dependent;
    }

    public Long getId() {
        return id;
    }

    public String getClaimNumber() {
        return claimNumber;
    }

    public Employee getEmployee() {
        return employee;
    }

    public EmployeeDependent getDependent() {
        return dependent;
    }

    public BigDecimal getTotalClaimedAmount() {
        return totalClaimedAmount;
    }

    public void setTotalClaimedAmount(BigDecimal totalClaimedAmount) {
        this.totalClaimedAmount = totalClaimedAmount;
    }

    public BigDecimal getTotalAllowedAmount() {
        return totalAllowedAmount;
    }

    public void setTotalAllowedAmount(BigDecimal totalAllowedAmount) {
        this.totalAllowedAmount = totalAllowedAmount;
    }

    public ReimbursementClaimStatus getStatus() {
        return status;
    }

    public void setStatus(ReimbursementClaimStatus status) {
        this.status = status;
    }

    public LocalDate getSubmissionDate() {
        return submissionDate;
    }

    public void setSubmissionDate(LocalDate submissionDate) {
        this.submissionDate = submissionDate;
    }

    public String getVerifiedBy() {
        return verifiedBy;
    }

    public void setVerifiedBy(String verifiedBy) {
        this.verifiedBy = verifiedBy;
    }

    public String getApprovedByFinance() {
        return approvedByFinance;
    }

    public void setApprovedByFinance(String approvedByFinance) {
        this.approvedByFinance = approvedByFinance;
    }

    public boolean isPickedUpForPayment() {
        return pickedUpForPayment;
    }

    public void setPickedUpForPayment(boolean pickedUpForPayment) {
        this.pickedUpForPayment = pickedUpForPayment;
    }

    public PaymentChannel getPaymentChannel() {
        return paymentChannel;
    }

    public void setPaymentChannel(PaymentChannel paymentChannel) {
        this.paymentChannel = paymentChannel;
    }

    public PayrollBatch getPayrollBatch() {
        return payrollBatch;
    }

    public void setPayrollBatch(PayrollBatch payrollBatch) {
        this.payrollBatch = payrollBatch;
    }

    public String getTreatmentDescription() {
        return treatmentDescription;
    }

    public void setTreatmentDescription(String treatmentDescription) {
        this.treatmentDescription = treatmentDescription;
    }

    public String getIllnessLocation() {
        return illnessLocation;
    }

    public void setIllnessLocation(String illnessLocation) {
        this.illnessLocation = illnessLocation;
    }

    public LocalDate getTreatmentStartDate() {
        return treatmentStartDate;
    }

    public void setTreatmentStartDate(LocalDate treatmentStartDate) {
        this.treatmentStartDate = treatmentStartDate;
    }

    public LocalDate getTreatmentCompletionDate() {
        return treatmentCompletionDate;
    }

    public void setTreatmentCompletionDate(LocalDate treatmentCompletionDate) {
        this.treatmentCompletionDate = treatmentCompletionDate;
    }

    public boolean isContinuingTreatment() {
        return continuingTreatment;
    }

    public void setContinuingTreatment(boolean continuingTreatment) {
        this.continuingTreatment = continuingTreatment;
    }

    public int getCurrentVersion() {
        return currentVersion;
    }

    public void setCurrentVersion(int currentVersion) {
        this.currentVersion = currentVersion;
    }

    public boolean isPaymentReadyFromAuthorityGate() {
        return paymentReadyFromAuthorityGate;
    }

    public void setPaymentReadyFromAuthorityGate(boolean paymentReadyFromAuthorityGate) {
        this.paymentReadyFromAuthorityGate = paymentReadyFromAuthorityGate;
    }

    public MedicalPhysicalBillStatus getPhysicalBillStatus() {
        return physicalBillStatus;
    }

    public void setPhysicalBillStatus(MedicalPhysicalBillStatus physicalBillStatus) {
        this.physicalBillStatus = physicalBillStatus;
    }

    public Instant getPhysicalBillStatusAt() {
        return physicalBillStatusAt;
    }

    public void setPhysicalBillStatusAt(Instant physicalBillStatusAt) {
        this.physicalBillStatusAt = physicalBillStatusAt;
    }

    public Employee getPhysicalBillStatusByEmployee() {
        return physicalBillStatusByEmployee;
    }

    public void setPhysicalBillStatusByEmployee(Employee physicalBillStatusByEmployee) {
        this.physicalBillStatusByEmployee = physicalBillStatusByEmployee;
    }

    public String getPhysicalBillRemarks() {
        return physicalBillRemarks;
    }

    public void setPhysicalBillRemarks(String physicalBillRemarks) {
        this.physicalBillRemarks = physicalBillRemarks;
    }

    public Instant getPhysicalBillCheckCompletedAt() {
        return physicalBillCheckCompletedAt;
    }

    public void setPhysicalBillCheckCompletedAt(Instant physicalBillCheckCompletedAt) {
        this.physicalBillCheckCompletedAt = physicalBillCheckCompletedAt;
    }

    public Employee getPhysicalBillCheckCompletedByEmployee() {
        return physicalBillCheckCompletedByEmployee;
    }

    public void setPhysicalBillCheckCompletedByEmployee(Employee physicalBillCheckCompletedByEmployee) {
        this.physicalBillCheckCompletedByEmployee = physicalBillCheckCompletedByEmployee;
    }

    public MedicalFinanceBillStatus getFinanceBillStatus() {
        return financeBillStatus;
    }

    public void setFinanceBillStatus(MedicalFinanceBillStatus financeBillStatus) {
        this.financeBillStatus = financeBillStatus;
    }

    public Instant getFinanceBillStatusAt() {
        return financeBillStatusAt;
    }

    public void setFinanceBillStatusAt(Instant financeBillStatusAt) {
        this.financeBillStatusAt = financeBillStatusAt;
    }

    public Employee getFinanceBillStatusByEmployee() {
        return financeBillStatusByEmployee;
    }

    public void setFinanceBillStatusByEmployee(Employee financeBillStatusByEmployee) {
        this.financeBillStatusByEmployee = financeBillStatusByEmployee;
    }

    public String getFinanceExaminationNote() {
        return financeExaminationNote;
    }

    public void setFinanceExaminationNote(String financeExaminationNote) {
        this.financeExaminationNote = financeExaminationNote;
    }

    public String getFinanceReturnReason() {
        return financeReturnReason;
    }

    public void setFinanceReturnReason(String financeReturnReason) {
        this.financeReturnReason = financeReturnReason;
    }

    public Integer getCutoffCycleYear() {
        return cutoffCycleYear;
    }

    public void setCutoffCycleYear(Integer cutoffCycleYear) {
        this.cutoffCycleYear = cutoffCycleYear;
    }

    public Integer getCutoffCycleMonth() {
        return cutoffCycleMonth;
    }

    public void setCutoffCycleMonth(Integer cutoffCycleMonth) {
        this.cutoffCycleMonth = cutoffCycleMonth;
    }

    public MedicalDraftPreparationStatus getDraftPreparationStatus() {
        return draftPreparationStatus;
    }

    public void setDraftPreparationStatus(MedicalDraftPreparationStatus draftPreparationStatus) {
        this.draftPreparationStatus = draftPreparationStatus;
    }

    public Instant getManualPrepAcknowledgedAt() {
        return manualPrepAcknowledgedAt;
    }

    public void setManualPrepAcknowledgedAt(Instant manualPrepAcknowledgedAt) {
        this.manualPrepAcknowledgedAt = manualPrepAcknowledgedAt;
    }

    public Employee getManualPrepAcknowledgedByEmployee() {
        return manualPrepAcknowledgedByEmployee;
    }

    public void setManualPrepAcknowledgedByEmployee(Employee manualPrepAcknowledgedByEmployee) {
        this.manualPrepAcknowledgedByEmployee = manualPrepAcknowledgedByEmployee;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    @Override
    public String auditEntityName() {
        return "MedicalClaim";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("claimNumber", claimNumber);
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("dependentId", dependent != null ? dependent.getId() : null);
        snapshot.put("totalClaimedAmount", totalClaimedAmount);
        snapshot.put("totalAllowedAmount", totalAllowedAmount);
        snapshot.put("status", status);
        snapshot.put("submissionDate", submissionDate);
        snapshot.put("verifiedBy", verifiedBy);
        snapshot.put("approvedByFinance", approvedByFinance);
        snapshot.put("treatmentDescription", treatmentDescription);
        snapshot.put("illnessLocation", illnessLocation);
        snapshot.put("treatmentStartDate", treatmentStartDate);
        snapshot.put("treatmentCompletionDate", treatmentCompletionDate);
        snapshot.put("continuingTreatment", continuingTreatment);
        snapshot.put("currentVersion", currentVersion);
        snapshot.put("paymentReadyFromAuthorityGate", paymentReadyFromAuthorityGate);
        snapshot.put("draftPreparationStatus", draftPreparationStatus);
        snapshot.put("deletedAt", deletedAt);
        return snapshot;
    }
}
