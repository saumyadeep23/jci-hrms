package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;
import java.time.LocalDate;

/** Immutable evidence snapshot of a V131 retention policy as governed by V138. */
@Entity @Table(name = "retention_policy_revisions")
public class RetentionPolicyRevision {
 @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "retention_policy_id", nullable = false) private RetentionPolicy retentionPolicy;
 @Column(name = "revision_number", nullable = false) private Long revisionNumber;
 @Column(name = "effective_from", nullable = false) private LocalDate effectiveFrom;
 @Column(name = "effective_to") private LocalDate effectiveTo;
 @Enumerated(EnumType.STRING) @Column(name = "retention_mode", nullable = false) private RetentionMode retentionMode;
 @Column(name = "retention_period") private Integer retentionPeriod;
 @Enumerated(EnumType.STRING) @Column(name = "retention_unit") private RetentionUnit retentionUnit;
 @Enumerated(EnumType.STRING) @Column(name = "retention_basis") private RetentionBasis retentionBasis;
 @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
 protected RetentionPolicyRevision() {}
 public RetentionPolicyRevision(RetentionPolicy policy, Long number, LocalDate from, LocalDate to, RetentionMode mode, Integer period, RetentionUnit unit, RetentionBasis basis) { retentionPolicy=policy; revisionNumber=number; effectiveFrom=from; effectiveTo=to; retentionMode=mode; retentionPeriod=period; retentionUnit=unit; retentionBasis=basis; }
 public Long getId(){return id;} public RetentionPolicy getRetentionPolicy(){return retentionPolicy;} public Long getRevisionNumber(){return revisionNumber;} public LocalDate getEffectiveFrom(){return effectiveFrom;} public LocalDate getEffectiveTo(){return effectiveTo;} public RetentionMode getRetentionMode(){return retentionMode;} public Integer getRetentionPeriod(){return retentionPeriod;} public RetentionUnit getRetentionUnit(){return retentionUnit;} public RetentionBasis getRetentionBasis(){return retentionBasis;}
}
