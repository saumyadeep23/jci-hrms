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
import java.util.UUID;

/**
 * approverPost/approverEmployee are the supervisor SupervisorResolutionService
 * dynamically resolved when this application was submitted (FR-DOA.5/6) -
 * not necessarily who ultimately clicks approve/reject, since there's no
 * authentication in this app yet to verify that.
 */
@Entity
@Table(name = "leave_applications")
@SQLRestriction("deleted_at IS NULL")
@EntityListeners(AuditableEntityListener.class)
public class LeaveApplication implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "leave_type_id", nullable = false)
    private LeaveType leaveType;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "total_days", nullable = false, precision = 4, scale = 1)
    private BigDecimal totalDays;

    @Column(name = "reason", nullable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LeaveApplicationStatus status = LeaveApplicationStatus.DRAFT;

    /** FIRST_HALF/SECOND_HALF is only meaningful for CL - LeaveValidationService (Phase D) enforces that, not a DB constraint (a CHECK can't reference leave_types.code). */
    @Enumerated(EnumType.STRING)
    @Column(name = "leave_session", nullable = false, length = 12)
    private LeaveSession leaveSession = LeaveSession.FULL_DAY;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approver_post_id")
    private PostMaster approverPost;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approver_employee_id")
    private Employee approverEmployee;

    /** Whose desk the file is on right now - starts as approverEmployee at submit() time, then moves with every forward(). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "current_assigned_to")
    private Employee currentAssignedTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "workflow_stage", nullable = false, length = 20)
    private LeaveWorkflowStage workflowStage = LeaveWorkflowStage.DRAFT;

    /** Links a contiguous full-day CL+RH pair submitted together (CombinedLeaveApplicationService) - null for every ordinary standalone application. */
    @Column(name = "group_application_id")
    private UUID groupApplicationId;

    /** Which holidays row (holiday_type = RESTRICTED) an RH application observes - see V36's reconciliation note on rh_entry_id -> holidays. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rh_entry_id")
    private Holiday rhEntry;

    /** EL-only: how this application's totalDays split against the enjoyable/encashable entitlement sub-ledgers (Favorable Preservation debit order) - null for every non-EL application. */
    @Column(name = "debited_enjoyable_days", precision = 5, scale = 2)
    private BigDecimal debitedEnjoyableDays;

    @Column(name = "debited_encashable_days", precision = 5, scale = 2)
    private BigDecimal debitedEncashableDays;

    @Column(name = "debited_buffer_days", precision = 8, scale = 4)
    private BigDecimal debitedBufferDays;

    @Column(name = "debited_permanent_days", precision = 8, scale = 4)
    private BigDecimal debitedPermanentDays;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "statutory_debit_entry_id")
    private LeaveLedgerEntry statutoryDebitEntry;

    @Column(name = "outstation_intent", nullable = false)
    private boolean outstationIntent;

    @Column(name = "outstation_departure_at")
    private Instant outstationDepartureAt;

    @Column(name = "outstation_return_at")
    private Instant outstationReturnAt;

    @Column(name = "outstation_address", length = 500)
    private String outstationAddress;

    @Column(name = "outstation_contact", length = 100)
    private String outstationContact;

    @Enumerated(EnumType.STRING)
    @Column(name = "commuted_category", length = 40)
    private CommutedLeaveCategory commutedCategory;

    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "medical_document_id")
    private EmployeeDocument medicalDocument;
    @Column(name = "medical_authority", length = 250) private String medicalAuthority;
    @Column(name = "medical_document_date") private LocalDate medicalDocumentDate;
    @Column(name = "medical_submitted_at") private Instant medicalSubmittedAt;
    @Enumerated(EnumType.STRING) @Column(name = "medical_verification_status", length = 20)
    private DocumentVerificationStatus medicalVerificationStatus;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "medical_verified_by") private Employee medicalVerifiedBy;
    @Column(name = "medical_verified_at") private Instant medicalVerifiedAt;
    @Column(name = "medical_verification_remarks", length = 1000) private String medicalVerificationRemarks;

    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "fitness_document_id") private EmployeeDocument fitnessDocument;
    @Enumerated(EnumType.STRING) @Column(name = "fitness_verification_status", length = 20)
    private DocumentVerificationStatus fitnessVerificationStatus;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "fitness_verified_by") private Employee fitnessVerifiedBy;
    @Column(name = "fitness_verified_at") private Instant fitnessVerifiedAt;
    @Column(name = "actual_resumption_date") private LocalDate actualResumptionDate;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "qualifying_parent_leave_id") private LeaveApplication qualifyingParentLeave;

    /** V118 - JCI Leave Policy layer: category details entered by the applicant, the effective rule that governed the application (immutable snapshot) and its accounting / pay consequence. */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON) @Column(name = "category_details", columnDefinition = "jsonb") private Map<String, Object> categoryDetails;
    @Column(name = "policy_rule_id") private Long policyRuleId;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON) @Column(name = "policy_snapshot", columnDefinition = "jsonb") private Map<String, Object> policySnapshot;
    @Column(name = "accounting_mode", length = 20) private String accountingMode;
    @Column(name = "pay_consequence", length = 30) private String payConsequence;
    @Column(name = "abroad_visit", nullable = false) private boolean abroadVisit;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "personnel_cleared_by") private Employee personnelClearedBy;
    @Column(name = "personnel_cleared_at") private Instant personnelClearedAt;
    @Column(name = "personnel_clearance_remarks", length = 1000) private String personnelClearanceRemarks;

    /** Policy 14: the sanctioned application this one was converted from (immutable link). */
    @Column(name = "converted_from_application_id") private Long convertedFromApplicationId;
    public Long getConvertedFromApplicationId() { return convertedFromApplicationId; }
    public void setConvertedFromApplicationId(Long value) { this.convertedFromApplicationId = value; }

    public Map<String, Object> getCategoryDetails() { return categoryDetails; }
    public void setCategoryDetails(Map<String, Object> value) { this.categoryDetails = value; }
    public Long getPolicyRuleId() { return policyRuleId; }
    public Map<String, Object> getPolicySnapshot() { return policySnapshot; }
    public String getAccountingMode() { return accountingMode; }
    public String getPayConsequence() { return payConsequence; }
    /** Recorded once per (re)validation: the rule that governed the application and the consequences it produced. */
    public void applyPolicy(Long ruleId, Map<String, Object> snapshot, String accountingMode, String payConsequence) {
        this.policyRuleId = ruleId; this.policySnapshot = snapshot; this.accountingMode = accountingMode; this.payConsequence = payConsequence;
    }
    public boolean isAbroadVisit() { return abroadVisit; }
    public void setAbroadVisit(boolean value) { this.abroadVisit = value; }
    public Employee getPersonnelClearedBy() { return personnelClearedBy; }
    public Instant getPersonnelClearedAt() { return personnelClearedAt; }
    public String getPersonnelClearanceRemarks() { return personnelClearanceRemarks; }
    public void recordPersonnelClearance(Employee by, String remarks) { this.personnelClearedBy = by; this.personnelClearedAt = Instant.now(); this.personnelClearanceRemarks = remarks; }

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected LeaveApplication() {
    }

    public LeaveApplication(Employee employee, LeaveType leaveType, LocalDate startDate, LocalDate endDate,
                             BigDecimal totalDays, String reason) {
        this(employee, leaveType, startDate, endDate, totalDays, reason, LeaveSession.FULL_DAY);
    }

    public LeaveApplication(Employee employee, LeaveType leaveType, LocalDate startDate, LocalDate endDate,
                             BigDecimal totalDays, String reason, LeaveSession leaveSession) {
        this.employee = employee;
        this.leaveType = leaveType;
        this.startDate = startDate;
        this.endDate = endDate;
        this.totalDays = totalDays;
        this.reason = reason;
        this.leaveSession = leaveSession;
    }

    public Long getId() {
        return id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public LeaveType getLeaveType() {
        return leaveType;
    }

    /** Only ever called on a DRAFT application - see LeaveApplicationService.update(). */
    public void setLeaveType(LeaveType leaveType) {
        this.leaveType = leaveType;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public BigDecimal getTotalDays() {
        return totalDays;
    }

    public void setTotalDays(BigDecimal totalDays) {
        this.totalDays = totalDays;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LeaveApplicationStatus getStatus() {
        return status;
    }

    public void setStatus(LeaveApplicationStatus status) {
        this.status = status;
    }

    public LeaveSession getLeaveSession() {
        return leaveSession;
    }

    public void setLeaveSession(LeaveSession leaveSession) {
        this.leaveSession = leaveSession;
    }

    public PostMaster getApproverPost() {
        return approverPost;
    }

    public void setApproverPost(PostMaster approverPost) {
        this.approverPost = approverPost;
    }

    public Employee getApproverEmployee() {
        return approverEmployee;
    }

    public void setApproverEmployee(Employee approverEmployee) {
        this.approverEmployee = approverEmployee;
    }

    public Employee getCurrentAssignedTo() {
        return currentAssignedTo;
    }

    public void setCurrentAssignedTo(Employee currentAssignedTo) {
        this.currentAssignedTo = currentAssignedTo;
    }

    public LeaveWorkflowStage getWorkflowStage() {
        return workflowStage;
    }

    public void setWorkflowStage(LeaveWorkflowStage workflowStage) {
        this.workflowStage = workflowStage;
    }

    public UUID getGroupApplicationId() {
        return groupApplicationId;
    }

    public void setGroupApplicationId(UUID groupApplicationId) {
        this.groupApplicationId = groupApplicationId;
    }

    public Holiday getRhEntry() {
        return rhEntry;
    }

    public void setRhEntry(Holiday rhEntry) {
        this.rhEntry = rhEntry;
    }

    public BigDecimal getDebitedEnjoyableDays() {
        return debitedEnjoyableDays;
    }

    public void setDebitedEnjoyableDays(BigDecimal debitedEnjoyableDays) {
        this.debitedEnjoyableDays = debitedEnjoyableDays;
    }

    public BigDecimal getDebitedEncashableDays() {
        return debitedEncashableDays;
    }

    public void setDebitedEncashableDays(BigDecimal debitedEncashableDays) {
        this.debitedEncashableDays = debitedEncashableDays;
    }

    public BigDecimal getDebitedBufferDays() { return debitedBufferDays; }
    public void setDebitedBufferDays(BigDecimal value) { debitedBufferDays = value; }
    public BigDecimal getDebitedPermanentDays() { return debitedPermanentDays; }
    public void setDebitedPermanentDays(BigDecimal value) { debitedPermanentDays = value; }
    public LeaveLedgerEntry getStatutoryDebitEntry() { return statutoryDebitEntry; }
    public void setStatutoryDebitEntry(LeaveLedgerEntry value) { statutoryDebitEntry = value; }

    public boolean isOutstationIntent() { return outstationIntent; }
    public void setOutstationIntent(boolean value) { outstationIntent = value; }
    public Instant getOutstationDepartureAt() { return outstationDepartureAt; }
    public void setOutstationDepartureAt(Instant value) { outstationDepartureAt = value; }
    public Instant getOutstationReturnAt() { return outstationReturnAt; }
    public void setOutstationReturnAt(Instant value) { outstationReturnAt = value; }
    public String getOutstationAddress() { return outstationAddress; }
    public void setOutstationAddress(String value) { outstationAddress = value; }
    public String getOutstationContact() { return outstationContact; }
    public void setOutstationContact(String value) { outstationContact = value; }
    public CommutedLeaveCategory getCommutedCategory(){return commutedCategory;}
    public void setCommutedCategory(CommutedLeaveCategory value){commutedCategory=value;}
    public EmployeeDocument getMedicalDocument(){return medicalDocument;}
    public void setMedicalDocument(EmployeeDocument value){medicalDocument=value;}
    public String getMedicalAuthority(){return medicalAuthority;}
    public void setMedicalAuthority(String value){medicalAuthority=value;}
    public LocalDate getMedicalDocumentDate(){return medicalDocumentDate;}
    public void setMedicalDocumentDate(LocalDate value){medicalDocumentDate=value;}
    public Instant getMedicalSubmittedAt(){return medicalSubmittedAt;}
    public void setMedicalSubmittedAt(Instant value){medicalSubmittedAt=value;}
    public DocumentVerificationStatus getMedicalVerificationStatus(){return medicalVerificationStatus;}
    public void setMedicalVerificationStatus(DocumentVerificationStatus value){medicalVerificationStatus=value;}
    public Employee getMedicalVerifiedBy(){return medicalVerifiedBy;}
    public void setMedicalVerifiedBy(Employee value){medicalVerifiedBy=value;}
    public Instant getMedicalVerifiedAt(){return medicalVerifiedAt;}
    public void setMedicalVerifiedAt(Instant value){medicalVerifiedAt=value;}
    public String getMedicalVerificationRemarks(){return medicalVerificationRemarks;}
    public void setMedicalVerificationRemarks(String value){medicalVerificationRemarks=value;}
    public EmployeeDocument getFitnessDocument(){return fitnessDocument;}
    public void setFitnessDocument(EmployeeDocument value){fitnessDocument=value;}
    public DocumentVerificationStatus getFitnessVerificationStatus(){return fitnessVerificationStatus;}
    public void setFitnessVerificationStatus(DocumentVerificationStatus value){fitnessVerificationStatus=value;}
    public Employee getFitnessVerifiedBy(){return fitnessVerifiedBy;}
    public void setFitnessVerifiedBy(Employee value){fitnessVerifiedBy=value;}
    public Instant getFitnessVerifiedAt(){return fitnessVerifiedAt;}
    public void setFitnessVerifiedAt(Instant value){fitnessVerifiedAt=value;}
    public LocalDate getActualResumptionDate(){return actualResumptionDate;}
    public void setActualResumptionDate(LocalDate value){actualResumptionDate=value;}
    public LeaveApplication getQualifyingParentLeave(){return qualifyingParentLeave;}
    public void setQualifyingParentLeave(LeaveApplication value){qualifyingParentLeave=value;}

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
        return "LeaveApplication";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("leaveTypeId", leaveType != null ? leaveType.getId() : null);
        snapshot.put("startDate", startDate);
        snapshot.put("endDate", endDate);
        snapshot.put("totalDays", totalDays);
        snapshot.put("status", status);
        snapshot.put("leaveSession", leaveSession);
        snapshot.put("approverPostId", approverPost != null ? approverPost.getId() : null);
        snapshot.put("approverEmployeeId", approverEmployee != null ? approverEmployee.getId() : null);
        snapshot.put("groupApplicationId", groupApplicationId);
        snapshot.put("rhEntryId", rhEntry != null ? rhEntry.getId() : null);
        snapshot.put("outstationIntent", outstationIntent);
        snapshot.put("outstationDepartureAt", outstationDepartureAt);
        snapshot.put("outstationReturnAt", outstationReturnAt);
        snapshot.put("deletedAt", deletedAt);
        return snapshot;
    }
}
