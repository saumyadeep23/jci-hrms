package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Controlled Religion master (PIMS Personal Particulars enhancement, V126).
 * minorityClassification is a fixed attribute of the religion itself, seeded
 * once from the nationally notified religious minority communities - it is
 * never set by an employee-facing API. See Employee.getReligion() /
 * deriveNationalMinorityClassification().
 */
@Entity
@Table(name = "religion_master")
public class ReligionMaster {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, length = 30)
    private String code;

    @Column(name = "label", nullable = false, length = 50)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "minority_classification", nullable = false, length = 20)
    private MinorityClassification minorityClassification;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ReligionMaster() {
    }

    public ReligionMaster(String code, String label, MinorityClassification minorityClassification, boolean active) {
        this.code = code;
        this.label = label;
        this.minorityClassification = minorityClassification;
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

    public MinorityClassification getMinorityClassification() {
        return minorityClassification;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
