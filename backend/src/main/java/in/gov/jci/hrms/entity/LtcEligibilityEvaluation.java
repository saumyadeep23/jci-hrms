package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import in.gov.jci.hrms.entity.LtcHomeTownSource;

/** Append-only audit record of each LTC eligibility evaluation. */
@Entity
@Table(name = "ltc_eligibility_evaluations")
public class LtcEligibilityEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;

    @Column(name = "evaluation_date", nullable = false)
    private LocalDate evaluationDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 20)
    private LtcEligibilityDecision decision;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reason_codes", nullable = false)
    private String reasonCodes = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "explanations", nullable = false)
    private String explanations = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "rule_versions", nullable = false)
    private String ruleVersions = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "prerequisites", nullable = false)
    private String prerequisites = "[]";

    @Column(name = "requested_by")
    private Long requestedBy;

    /** Home town value used at this evaluation — preserved for historical accuracy (never rewritten). */
    @Column(name = "resolved_home_town", length = 255)
    private String resolvedHomeTown;

    /** Which PIMS Core source provided the home town value (null when home town was not reached). */
    @Enumerated(EnumType.STRING)
    @Column(name = "home_town_source", length = 30)
    private LtcHomeTownSource homeTownSource;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public Employee getEmployee() { return employee; }
    public void setEmployee(Employee employee) { this.employee = employee; }
    public Instant getEvaluatedAt() { return evaluatedAt; }
    public void setEvaluatedAt(Instant evaluatedAt) { this.evaluatedAt = evaluatedAt; }
    public LocalDate getEvaluationDate() { return evaluationDate; }
    public void setEvaluationDate(LocalDate evaluationDate) { this.evaluationDate = evaluationDate; }
    public LtcEligibilityDecision getDecision() { return decision; }
    public void setDecision(LtcEligibilityDecision decision) { this.decision = decision; }
    public String getReasonCodes() { return reasonCodes; }
    public void setReasonCodes(String reasonCodes) { this.reasonCodes = reasonCodes; }
    public String getExplanations() { return explanations; }
    public void setExplanations(String explanations) { this.explanations = explanations; }
    public String getRuleVersions() { return ruleVersions; }
    public void setRuleVersions(String ruleVersions) { this.ruleVersions = ruleVersions; }
    public String getPrerequisites() { return prerequisites; }
    public void setPrerequisites(String prerequisites) { this.prerequisites = prerequisites; }
    public Long getRequestedBy() { return requestedBy; }
    public void setRequestedBy(Long requestedBy) { this.requestedBy = requestedBy; }
    public String getResolvedHomeTown() { return resolvedHomeTown; }
    public void setResolvedHomeTown(String resolvedHomeTown) { this.resolvedHomeTown = resolvedHomeTown; }
    public LtcHomeTownSource getHomeTownSource() { return homeTownSource; }
    public void setHomeTownSource(LtcHomeTownSource homeTownSource) { this.homeTownSource = homeTownSource; }
    public Instant getCreatedAt() { return createdAt; }
}
