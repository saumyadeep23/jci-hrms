package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.Instant;

@Entity
@Table(name = "seniority_registers")
public class SeniorityRegister {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "unit_code", nullable = false, unique = true, length = 60) private String unitCode;
    @Column(name = "cadre_code", nullable = false, length = 50) private String cadreCode;
    @Column(name = "grade_code", length = 50) private String gradeCode;
    @Column(name = "description", nullable = false, length = 300) private String description;
    @Column(name = "separation_rule_reference", length = 300) private String separationRuleReference;
    @Column(name = "representation_period_days") private Integer representationPeriodDays;
    @Column(name = "extension_authority_role", length = 80) private String extensionAuthorityRole;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 40) private SeniorityRegisterStatus status = SeniorityRegisterStatus.DRAFT;
    @Column(name = "representation_deadline") private Instant representationDeadline;
    @Column(name = "provisional_version_id") private java.util.UUID provisionalVersionId;
    @Column(name = "final_version_id") private java.util.UUID finalVersionId;
    @Column(name = "prepared_by", length = 100) private String preparedBy;
    @Column(name = "prepared_by_role", length = 80) private String preparedByRole;
    @Column(name = "provisional_published_by", length = 100) private String provisionalPublishedBy;
    @Column(name = "provisional_published_by_role", length = 80) private String provisionalPublishedByRole;
    @Column(name = "provisional_published_at") private Instant provisionalPublishedAt;
    @Column(name = "approved_by", length = 100) private String approvedBy;
    @Column(name = "approved_by_role", length = 80) private String approvedByRole;
    @Column(name = "approved_at") private Instant approvedAt;
    @Column(name = "final_published_by", length = 100) private String finalPublishedBy;
    @Column(name = "final_published_by_role", length = 80) private String finalPublishedByRole;
    @Column(name = "final_published_at") private Instant finalPublishedAt;
    @Column(name = "created_by", nullable = false, length = 100) private String createdBy;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version @Column(name = "version", nullable = false) private Long version;

    protected SeniorityRegister() {}

    public SeniorityRegister(String unitCode, String cadreCode, String gradeCode, String description, String actor) {
        this.unitCode = unitCode; this.cadreCode = cadreCode; this.gradeCode = gradeCode;
        this.description = description; this.createdBy = actor;
    }

    public void configure(Integer representationPeriodDays, String extensionAuthorityRole, String separationRuleReference) {
        this.representationPeriodDays = representationPeriodDays;
        this.extensionAuthorityRole = extensionAuthorityRole;
        this.separationRuleReference = separationRuleReference;
    }

    public void markPrepared(String actor, String role) {
        require(SeniorityRegisterStatus.DRAFT);
        preparedBy = actor; preparedByRole = role;
    }

    public void publishProvisional(java.util.UUID versionId, String actor, String role) {
        require(SeniorityRegisterStatus.DRAFT);
        if (representationPeriodDays == null || representationPeriodDays <= 0)
            throw new IllegalStateException("Representation period must be configured before provisional publication");
        provisionalVersionId = versionId;
        provisionalPublishedBy = actor; provisionalPublishedByRole = role;
        provisionalPublishedAt = Instant.now();
        representationDeadline = provisionalPublishedAt.plus(java.time.Duration.ofDays(representationPeriodDays));
        status = SeniorityRegisterStatus.PROVISIONAL_PUBLISHED;
    }

    public void closeRepresentations(String actor) {
        require(SeniorityRegisterStatus.PROVISIONAL_PUBLISHED);
        status = SeniorityRegisterStatus.REPRESENTATIONS_CLOSED;
    }

    public void approve(String actor, String role) {
        if (status != SeniorityRegisterStatus.PROVISIONAL_PUBLISHED && status != SeniorityRegisterStatus.REPRESENTATIONS_CLOSED)
            throw new IllegalStateException("Register must be in PROVISIONAL_PUBLISHED or REPRESENTATIONS_CLOSED status");
        if (createdBy.equalsIgnoreCase(actor))
            throw new IllegalStateException("Register creator cannot give final approval");
        if (preparedBy != null && preparedBy.equalsIgnoreCase(actor))
            throw new IllegalStateException("Maker cannot give final approval of their own preparation");
        approvedBy = actor; approvedByRole = role; approvedAt = Instant.now();
        status = SeniorityRegisterStatus.APPROVED;
    }

    public void publishFinal(java.util.UUID versionId, String actor, String role) {
        require(SeniorityRegisterStatus.APPROVED);
        finalVersionId = versionId;
        finalPublishedBy = actor; finalPublishedByRole = role;
        finalPublishedAt = Instant.now();
        status = SeniorityRegisterStatus.FINAL_PUBLISHED;
    }

    public void extendRepresentationDeadline(Instant newDeadline, String actor, String role) {
        if (status != SeniorityRegisterStatus.PROVISIONAL_PUBLISHED)
            throw new IllegalStateException("Can only extend deadline for PROVISIONAL_PUBLISHED registers");
        if (extensionAuthorityRole == null || extensionAuthorityRole.isBlank())
            throw new IllegalStateException("No extension authority is configured for this register");
        if (!role.equals(extensionAuthorityRole))
            throw new IllegalStateException("Only configured extension authority role '" + extensionAuthorityRole + "' may extend the deadline");
        this.representationDeadline = newDeadline;
    }

    public void supersede() { status = SeniorityRegisterStatus.SUPERSEDED; }

    private void require(SeniorityRegisterStatus expected) {
        if (status != expected) throw new IllegalStateException("Register must be " + expected + " but is " + status);
    }

    public Long getId() { return id; }
    public String getUnitCode() { return unitCode; }
    public String getCadreCode() { return cadreCode; }
    public String getGradeCode() { return gradeCode; }
    public String getDescription() { return description; }
    public String getSeparationRuleReference() { return separationRuleReference; }
    public Integer getRepresentationPeriodDays() { return representationPeriodDays; }
    public String getExtensionAuthorityRole() { return extensionAuthorityRole; }
    public SeniorityRegisterStatus getStatus() { return status; }
    public Instant getRepresentationDeadline() { return representationDeadline; }
    public java.util.UUID getProvisionalVersionId() { return provisionalVersionId; }
    public java.util.UUID getFinalVersionId() { return finalVersionId; }
    public String getPreparedBy() { return preparedBy; }
    public String getPreparedByRole() { return preparedByRole; }
    public String getProvisionalPublishedBy() { return provisionalPublishedBy; }
    public Instant getProvisionalPublishedAt() { return provisionalPublishedAt; }
    public String getApprovedBy() { return approvedBy; }
    public String getApprovedByRole() { return approvedByRole; }
    public Instant getApprovedAt() { return approvedAt; }
    public String getFinalPublishedBy() { return finalPublishedBy; }
    public Instant getFinalPublishedAt() { return finalPublishedAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
