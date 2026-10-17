package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="tada_da_duration_slab") public class TadaDaDurationSlab {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="policy_id") private TadaPolicy policy;
 @Column(name="applicable_to") private String applicableTo; @Column(name="min_minutes") private Integer minMinutes;
 @Column(name="min_inclusive") private boolean minInclusive; @Column(name="max_minutes") private Integer maxMinutes;
 @Column(name="max_inclusive") private boolean maxInclusive; @Column(name="rate_percent") private BigDecimal ratePercent;
 @Column(name="source_condition") private String sourceCondition; private boolean active; @Column(name="created_at") private Instant createdAt;
 public Long getId(){return id;} public TadaPolicy getPolicy(){return policy;} public String getApplicableTo(){return applicableTo;} public Integer getMinMinutes(){return minMinutes;} public boolean isMinInclusive(){return minInclusive;} public Integer getMaxMinutes(){return maxMinutes;} public boolean isMaxInclusive(){return maxInclusive;} public BigDecimal getRatePercent(){return ratePercent;} public String getSourceCondition(){return sourceCondition;} public boolean isActive(){return active;} public Instant getCreatedAt(){return createdAt;}
}
