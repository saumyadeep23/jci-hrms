package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/**
 * TA/DA policy master — top-level policy record (e.g. JCI_TADA_2017).
 * Journey entitlement rows reference this via tada_journey_entitlement.policy_id.
 */
@Entity
@Table(name = "tada_policy")
public class TadaPolicy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "policy_code", nullable = false, length = 50, unique = true)
    private String policyCode;

    @Column(name = "policy_name", nullable = false, length = 200)
    private String policyName;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "ACTIVE";

    @Column(name = "applicable_to", nullable = false, length = 20)
    private String applicableTo = "BOTH";

    @Column(name = "office_order_no", nullable = false, length = 150)
    private String approvalReference;

    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "office_order_date", nullable = false)
    private LocalDate officeOrderDate;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TadaPolicy() {}

    public Long getId() { return id; }
    public String getPolicyCode() { return policyCode; }
    public String getPolicyName() { return policyName; }
    public String getStatus() { return status; }
    public String getScope() { return applicableTo; }
    public String getApprovalReference() { return approvalReference; }
    public int getVersion() { return Math.toIntExact(version); }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public boolean isApplicableForLtc() { return "BOTH".equals(applicableTo) || "LTC".equals(applicableTo); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
