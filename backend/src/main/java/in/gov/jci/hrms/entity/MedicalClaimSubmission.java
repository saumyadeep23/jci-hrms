package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * MED-3: one immutable row per {@code MedicalClaimSubmissionService.submit()} call - the frozen
 * version a printable JCI-format claim and any review screen is rendered against
 * (MEDICAL_WORKFLOW_REQUIREMENTS.md point 3: "Freeze a submitted version ... Later corrections
 * require a new version through return/resubmission, not silent edits to the submitted version").
 * Never updated after creation.
 *
 * <p><b>Part A independent verification fix (V262)</b>: the treatment-episode and beneficiary
 * fields below are a snapshot taken once, at submit() time - {@code MedicalClaimPrintService} and
 * any review screen must read THESE, never {@code claim.getTreatmentDescription()}/{@code
 * claim.getDependent()} directly, which can legitimately change after a return-to-DRAFT
 * (MED-5's returnToEmployee) and before the next resubmission.
 */
@Entity
@Table(name = "medical_claim_submissions")
public class MedicalClaimSubmission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private MedicalClaim claim;

    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submitted_by_employee_id", nullable = false)
    private Employee submittedBy;

    @Column(name = "total_claimed_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalClaimedAmount;

    @Column(name = "treatment_description", columnDefinition = "TEXT")
    private String treatmentDescription;

    @Column(name = "illness_location", length = 200)
    private String illnessLocation;

    @Column(name = "treatment_start_date")
    private LocalDate treatmentStartDate;

    @Column(name = "treatment_completion_date")
    private LocalDate treatmentCompletionDate;

    @Column(name = "continuing_treatment", nullable = false)
    private boolean continuingTreatment;

    /** Traceability only - {@code beneficiaryName}/{@code beneficiaryRelationship}/{@code beneficiaryDateOfBirth} are authoritative. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "beneficiary_dependent_id")
    private EmployeeDependent beneficiaryDependent;

    @Column(name = "beneficiary_name", nullable = false, length = 150)
    private String beneficiaryName;

    @Column(name = "beneficiary_relationship", nullable = false, length = 50)
    private String beneficiaryRelationship;

    @Column(name = "beneficiary_date_of_birth")
    private LocalDate beneficiaryDateOfBirth;

    /** The grade scale code resolved at submission time, for audit of why a given rate master matched. */
    @Column(name = "employee_grade_scale_code", length = 50)
    private String employeeGradeScaleCode;

    /** MED-12A: derived, non-authoritative - comma-joined distinct generation ids referenced by
     * this submission's lines at freeze time, for an audit-trail convenience view. The
     * authoritative provenance is per-line, on MedicalClaimSubmissionLine.sourceGenerationLine. */
    @Column(name = "source_generation_ids")
    private String sourceGenerationIds;

    protected MedicalClaimSubmission() {
    }

    public MedicalClaimSubmission(MedicalClaim claim, int version, Instant submittedAt, Employee submittedBy,
                                   BigDecimal totalClaimedAmount, String treatmentDescription, String illnessLocation,
                                   LocalDate treatmentStartDate, LocalDate treatmentCompletionDate, boolean continuingTreatment,
                                   EmployeeDependent beneficiaryDependent, String beneficiaryName, String beneficiaryRelationship,
                                   LocalDate beneficiaryDateOfBirth, String employeeGradeScaleCode) {
        this.claim = claim;
        this.version = version;
        this.submittedAt = submittedAt;
        this.submittedBy = submittedBy;
        this.totalClaimedAmount = totalClaimedAmount;
        this.treatmentDescription = treatmentDescription;
        this.illnessLocation = illnessLocation;
        this.treatmentStartDate = treatmentStartDate;
        this.treatmentCompletionDate = treatmentCompletionDate;
        this.continuingTreatment = continuingTreatment;
        this.beneficiaryDependent = beneficiaryDependent;
        this.beneficiaryName = beneficiaryName;
        this.beneficiaryRelationship = beneficiaryRelationship;
        this.beneficiaryDateOfBirth = beneficiaryDateOfBirth;
        this.employeeGradeScaleCode = employeeGradeScaleCode;
    }

    public Long getId() {
        return id;
    }

    public MedicalClaim getClaim() {
        return claim;
    }

    public int getVersion() {
        return version;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Employee getSubmittedBy() {
        return submittedBy;
    }

    public BigDecimal getTotalClaimedAmount() {
        return totalClaimedAmount;
    }

    public String getTreatmentDescription() {
        return treatmentDescription;
    }

    public String getIllnessLocation() {
        return illnessLocation;
    }

    public LocalDate getTreatmentStartDate() {
        return treatmentStartDate;
    }

    public LocalDate getTreatmentCompletionDate() {
        return treatmentCompletionDate;
    }

    public boolean isContinuingTreatment() {
        return continuingTreatment;
    }

    public EmployeeDependent getBeneficiaryDependent() {
        return beneficiaryDependent;
    }

    public String getBeneficiaryName() {
        return beneficiaryName;
    }

    public String getBeneficiaryRelationship() {
        return beneficiaryRelationship;
    }

    public LocalDate getBeneficiaryDateOfBirth() {
        return beneficiaryDateOfBirth;
    }

    public String getEmployeeGradeScaleCode() {
        return employeeGradeScaleCode;
    }

    public String getSourceGenerationIds() {
        return sourceGenerationIds;
    }

    public void setSourceGenerationIds(String sourceGenerationIds) {
        this.sourceGenerationIds = sourceGenerationIds;
    }
}
