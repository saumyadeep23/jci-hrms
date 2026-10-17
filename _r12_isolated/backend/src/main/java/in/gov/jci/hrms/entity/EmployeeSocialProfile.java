package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import in.gov.jci.hrms.service.UdidSupport;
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
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One row per employee, feeding vw_jci_employee_master_360 and
 * ReservationRosterReportService (V31/V32 migrations). Optional - the
 * onboarding wizard only creates a row here if the candidate's Step 1/7
 * social-profile fields were actually filled in; ReservationRosterReportService
 * already COALESCEs a missing row to 'GEN' via its LEFT JOIN.
 *
 * <p>Implements {@link Auditable} (PIMS Personal Particulars Phase 2, V127) -
 * EWS/Ex-Servicemen/Disability are restricted personal data (DIS33)
 * and every create/update here is now captured the same way
 * Employee/EmployeeDependent already are.
 */
@Entity
@Table(name = "employee_social_profiles")
@EntityListeners(AuditableEntityListener.class)
public class EmployeeSocialProfile implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false, unique = true)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "social_category", nullable = false, length = 20)
    private SocialCategory socialCategory = SocialCategory.GEN;

    @Column(name = "sub_caste_community", length = 100)
    private String subCasteCommunity;

    @Column(name = "is_pwbd", nullable = false)
    private boolean pwbd = false;

    /**
     * Legacy free-text value (V31) - kept for historical rows recorded before
     * disabilityTypeMaster (V127) existed, or for a value HR/discovery
     * determines doesn't fit the controlled vocabulary (Spec Section 90).
     * New writes go through disabilityTypeMaster, not this field - see
     * EmployeeSocialProfileService.
     */
    @Column(name = "disability_type", length = 100)
    private String disabilityType;

    /** Authoritative controlled disability type going forward (V127, Spec Section 83/89). Null for legacy rows that only have the free-text disabilityType above. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "disability_type_id")
    private DisabilityTypeMaster disabilityTypeMaster;

    /** Exact certified percentage - the single authoritative stored value; the 5 approved bands are always derived from this, never independently stored (Spec Section 85 - see DisabilityPercentageBand.forExact). */
    @Column(name = "disability_percentage", precision = 5, scale = 2)
    private BigDecimal disabilityPercentage;

    /**
     * Two-value band chosen on Onboarding / Edit Employee (V146) - authoritative going forward; Double TA eligibility is derived
     * from it ({@link #isDoubleTaEligible()}). {@link #disabilityPercentage} above stays as the historical certified value and is
     * never overwritten by this.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "disability_percentage_band", length = 12)
    private DisabilityBand disabilityBand;

    /** Unique Disability ID - sensitive: normalised upper-case, format-checked in the DB, never audited, never listed (see UdidSupport). */
    @Column(name = "udid", length = 18)
    private String udid;

    @Column(name = "is_ex_serviceman", nullable = false)
    private boolean exServiceman = false;

    @Column(name = "is_ews", nullable = false)
    private boolean ews = false;

    @Column(name = "reservation_cert_no", length = 100)
    private String reservationCertNo;

    @Column(name = "cert_issuing_authority", length = 150)
    private String certIssuingAuthority;

    @Column(name = "cert_issue_date")
    private LocalDate certIssueDate;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected EmployeeSocialProfile() {
    }

    public EmployeeSocialProfile(Employee employee, SocialCategory socialCategory) {
        this.employee = employee;
        this.socialCategory = socialCategory != null ? socialCategory : SocialCategory.GEN;
    }

    public Long getId() {
        return id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public SocialCategory getSocialCategory() {
        return socialCategory;
    }

    public void setSocialCategory(SocialCategory socialCategory) {
        this.socialCategory = socialCategory;
    }

    public String getSubCasteCommunity() {
        return subCasteCommunity;
    }

    public void setSubCasteCommunity(String subCasteCommunity) {
        this.subCasteCommunity = subCasteCommunity;
    }

    public boolean isPwbd() {
        return pwbd;
    }

    public void setPwbd(boolean pwbd) {
        this.pwbd = pwbd;
    }

    public String getDisabilityType() {
        return disabilityType;
    }

    public void setDisabilityType(String disabilityType) {
        this.disabilityType = disabilityType;
    }

    public DisabilityTypeMaster getDisabilityTypeMaster() {
        return disabilityTypeMaster;
    }

    public void setDisabilityTypeMaster(DisabilityTypeMaster disabilityTypeMaster) {
        this.disabilityTypeMaster = disabilityTypeMaster;
    }

    public BigDecimal getDisabilityPercentage() {
        return disabilityPercentage;
    }

    public void setDisabilityPercentage(BigDecimal disabilityPercentage) {
        this.disabilityPercentage = disabilityPercentage;
    }

    public DisabilityBand getDisabilityBand() {
        return disabilityBand;
    }

    public void setDisabilityBand(DisabilityBand disabilityBand) {
        this.disabilityBand = disabilityBand;
    }

    public String getUdid() {
        return udid;
    }

    public void setUdid(String udid) {
        this.udid = udid;
    }

    /** The stored band, else the band derived (never persisted here) from a historical certified percentage; null if neither exists. */
    public DisabilityBand effectiveDisabilityBand() {
        if (!pwbd) return null;
        return disabilityBand != null ? disabilityBand : DisabilityBand.fromPercentage(disabilityPercentage);
    }

    /**
     * Server-derived Double TA eligibility - the ONLY source of truth for it, never a stored or user-editable flag. Fails closed:
     * no disability declared, or no band/percentage on record, means not eligible.
     */
    public boolean isDoubleTaEligible() {
        DisabilityBand band = effectiveDisabilityBand();
        return band != null && band.isDoubleTaEligible();
    }

    /** True when an explicit band disagrees with the band a historical certified percentage would give - flagged for HR review, never auto-corrected. */
    public boolean hasLegacyPercentageConflict() {
        DisabilityBand fromPercentage = disabilityPercentage == null ? null : DisabilityBand.fromPercentage(disabilityPercentage);
        return pwbd && disabilityBand != null && fromPercentage != null && disabilityBand != fromPercentage;
    }

    public boolean isExServiceman() {
        return exServiceman;
    }

    public void setExServiceman(boolean exServiceman) {
        this.exServiceman = exServiceman;
    }

    public boolean isEws() {
        return ews;
    }

    public void setEws(boolean ews) {
        this.ews = ews;
    }

    public String getReservationCertNo() {
        return reservationCertNo;
    }

    public void setReservationCertNo(String reservationCertNo) {
        this.reservationCertNo = reservationCertNo;
    }

    public String getCertIssuingAuthority() {
        return certIssuingAuthority;
    }

    public void setCertIssuingAuthority(String certIssuingAuthority) {
        this.certIssuingAuthority = certIssuingAuthority;
    }

    public LocalDate getCertIssueDate() {
        return certIssueDate;
    }

    public void setCertIssueDate(LocalDate certIssueDate) {
        this.certIssueDate = certIssueDate;
    }

    @Override
    public String auditEntityName() {
        return "EmployeeSocialProfile";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("socialCategory", socialCategory);
        snapshot.put("isPwbd", pwbd);
        snapshot.put("disabilityType", disabilityType);
        snapshot.put("disabilityTypeId", disabilityTypeMaster != null ? disabilityTypeMaster.getId() : null);
        snapshot.put("disabilityPercentage", disabilityPercentage);
        snapshot.put("disabilityBand", disabilityBand);
        snapshot.put("doubleTaEligible", isDoubleTaEligible());
        // UDID is a sensitive identifier: the audit trail never records the value - only a short one-way fingerprint, so that
        // "a UDID was set / changed / cleared" is still auditable. The value is visible only on the HR-authorised single-employee form.
        snapshot.put("udidFingerprint", UdidSupport.fingerprint(udid));
        snapshot.put("isExServiceman", exServiceman);
        snapshot.put("isEws", ews);
        return snapshot;
    }
}
