package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A Release 08 R&P decision case.  It freezes evidence and may approve a panel,
 * but deliberately has no mutation path to post master or post incumbency.
 */
@Entity
@Table(name = "rp_case")
public class RpCase {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "case_number", nullable = false, unique = true, length = 100)
    private String caseNumber;
    @Column(name = "cadre_code", nullable = false, length = 50)
    private String cadreCode;
    @Column(name = "vacancy_year", nullable = false)
    private int vacancyYear;
    @Column(name = "cut_off_date", nullable = false)
    private Instant cutOffDate;
    /** Opaque until the separately-governed Release 13 authoritative register is available. */
    @Column(name = "seniority_version_id", nullable = false)
    private UUID seniorityVersionId;
    @Enumerated(EnumType.STRING)
    @Column(name = "case_type", nullable = false, length = 30)
    private RpCaseType caseType;
    @Enumerated(EnumType.STRING)
    @Column(name = "case_status", nullable = false, length = 30)
    private RpCaseStatus caseStatus = RpCaseStatus.DRAFT;
    @Column(name = "valid_until")
    private Instant validUntil;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "department_id")
    private Department department;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "ro_id")
    private RegionalOffice regionalOffice;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "dpc_id")
    private DepartmentalPurchaseCentre dpc;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "feeder_group_id")
    private SanctionedScaleGroup feederGroup;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "target_group_id")
    private SanctionedScaleGroup targetGroup;
    @Column(name = "frozen_at") private Instant frozenAt;
    @Column(name = "freeze_hash", length = 128) private String freezeHash;
    @Column(name = "proceedings_reference", length = 200) private String proceedingsReference;
    @Column(name = "proceedings_remarks", columnDefinition = "TEXT") private String proceedingsRemarks;
    @Column(name = "created_by", nullable = false, length = 100) private String createdBy;
    @Column(name = "created_by_role", nullable = false, length = 50) private String createdByRole = "HR_MAKER_PERS";
    @Column(name = "recorded_by", length = 100) private String recordedBy;
    @Column(name = "approved_by", length = 100) private String approvedBy;
    @Column(name = "approved_at") private Instant approvedAt;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Version @Column(name = "version", nullable = false) private Long version;

    protected RpCase() { }
    public RpCase(String number, String cadreCode, int vacancyYear, LocalDate cutOffDate,
                  UUID seniorityVersionId, RpCaseType caseType, String actor) {
        this.caseNumber = number;
        this.cadreCode = cadreCode;
        this.vacancyYear = vacancyYear;
        this.cutOffDate = cutOffDate.atTime(23, 59, 59).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant();
        this.seniorityVersionId = seniorityVersionId;
        this.caseType = caseType;
        this.createdBy = actor;
    }
    public UUID getId() { return id; }
    public String getCaseNumber() { return caseNumber; }
    public RpCaseStatus getCaseStatus() { return caseStatus; }
    public RpCaseType getCaseType() { return caseType; }
    public Instant getCutOffDate() { return cutOffDate; }
    public UUID getSeniorityVersionId() { return seniorityVersionId; }
    public String getCreatedBy() { return createdBy; }
    public String getApprovedBy() { return approvedBy; }
    public Instant getValidUntil() { return validUntil; }
    public String getCadreCode() { return cadreCode; }
    public int getVacancyYear() { return vacancyYear; }
    public String getProceedingsReference() { return proceedingsReference; }
    public String getProceedingsRemarks() { return proceedingsRemarks; }
    public SanctionedScaleGroup getTargetGroup() { return targetGroup; }
    public void setScope(Department department, RegionalOffice regionalOffice,
                         DepartmentalPurchaseCentre dpc, SanctionedScaleGroup feederGroup,
                         SanctionedScaleGroup targetGroup) {
        this.department = department; this.regionalOffice = regionalOffice; this.dpc = dpc;
        this.feederGroup = feederGroup; this.targetGroup = targetGroup;
    }
    public void freeze(String hash) { require(RpCaseStatus.DRAFT); caseStatus = RpCaseStatus.FROZEN; frozenAt = Instant.now(); freezeHash = hash; }
    public void recordProceedings(String actor, String reference, String remarks) { require(RpCaseStatus.FROZEN); caseStatus = RpCaseStatus.PROCEEDINGS_RECORDED; recordedBy = actor; proceedingsReference = reference; proceedingsRemarks = remarks; }
    public void approve(String actor) { require(RpCaseStatus.PROCEEDINGS_RECORDED); if (createdBy.equalsIgnoreCase(actor)) throw new IllegalStateException("Case maker cannot approve the same case"); caseStatus = RpCaseStatus.APPROVED; approvedBy = actor; approvedAt = Instant.now(); validUntil = approvedAt.plus(java.time.Duration.ofDays(365)); }
    private void require(RpCaseStatus expected) { if (caseStatus != expected) throw new IllegalStateException("Case must be " + expected + " but is " + caseStatus); }
}
