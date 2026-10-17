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
 * Controlled Mother Language master (PIMS Personal Particulars enhancement,
 * V126) - the 22 languages of the Eighth Schedule to the Constitution of
 * India. Deliberately data, not a Java enum, so the approved population is
 * governed as master data rather than requiring a code change. Distinct from
 * the pre-existing free-text Employee.motherTongue (V27) - see
 * EmployeeService/Employee.java for why the two fields are not merged.
 */
@Entity
@Table(name = "language_master")
public class LanguageMaster {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, length = 20)
    private String code;

    @Column(name = "label", nullable = false, length = 50)
    private String label;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LanguageMaster() {
    }

    public LanguageMaster(String code, String label, boolean active) {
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

    public Instant getCreatedAt() {
        return createdAt;
    }
}
