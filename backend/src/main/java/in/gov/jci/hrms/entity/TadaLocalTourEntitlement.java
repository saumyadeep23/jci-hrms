package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="tada_local_tour_entitlement") public class TadaLocalTourEntitlement {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id; @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="policy_id") private TadaPolicy policy; @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="grade_scale_id") private GradeScaleMaster gradeScale;
 @Column(name="minimum_distance_km") private BigDecimal minimumDistanceKm; @Column(name="rate_basis") private String rateBasis; @Column(name="daily_rate") private BigDecimal dailyRate; private String conditions; private boolean active; @Column(name="created_at") private Instant createdAt;
 public Long getId(){return id;} public TadaPolicy getPolicy(){return policy;} public GradeScaleMaster getGradeScale(){return gradeScale;} public BigDecimal getMinimumDistanceKm(){return minimumDistanceKm;} public String getRateBasis(){return rateBasis;} public BigDecimal getDailyRate(){return dailyRate;} public String getConditions(){return conditions;} public boolean isActive(){return active;} public Instant getCreatedAt(){return createdAt;}
}
