package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Controlled Disability Type master (PIMS Personal Particulars Phase 2,
 * V127) - the 7 approved categories (Locomotor/Mobility, Visual, Hearing,
 * Speech and Language, Intellectual/Cognitive, Mental Illness/Psychiatric,
 * Multiple Disabilities), following the same seeded-reference-table pattern
 * as ReligionMaster/LanguageMaster (V126) rather than a Java enum, so the
 * approved population can be governed without a code change (Spec Section
 * 89). See EmployeeSocialProfile.getDisabilityTypeMaster() - the legacy
 * free-text employee_social_profiles.disability_type column is kept
 * separately for historical values that predate this table or don't fit the
 * controlled vocabulary; it is never written to by new code.
 */
@Entity
@Table(name = "disability_type_master")
public class DisabilityTypeMaster {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "label", nullable = false, length = 60)
    private String label;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /** HR-approved SUGGESTED replacement for a retired category (V146); applied only when HR confirms - never automatically. */
    @Column(name = "superseded_by_code", length = 40)
    private String supersededByCode;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DisabilityTypeMaster() {
    }

    public DisabilityTypeMaster(String code, String label, boolean active) {
        this.code = code;
        this.label = label;
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public boolean isActive() {
        return active;
    }

    public String getSupersededByCode() {
        return supersededByCode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
