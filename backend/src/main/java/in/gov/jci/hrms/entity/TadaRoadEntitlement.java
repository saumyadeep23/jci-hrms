package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.math.BigDecimal; import java.time.Instant;
@Entity @Table(name="tada_road_entitlement") public class TadaRoadEntitlement {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id; @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="policy_id") private TadaPolicy policy; @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="grade_scale_id") private GradeScaleMaster gradeScale;
 @Column(name="vehicle_type") private String vehicleType; private boolean admissible; @Column(name="fare_basis") private String fareBasis; @Column(name="rate_per_km") private BigDecimal ratePerKm; @Column(name="max_amount") private BigDecimal maxAmount; private String conditions; private boolean active; @Column(name="created_at") private Instant createdAt;
 public Long getId(){return id;} public TadaPolicy getPolicy(){return policy;} public GradeScaleMaster getGradeScale(){return gradeScale;} public String getVehicleType(){return vehicleType;} public boolean isAdmissible(){return admissible;} public String getFareBasis(){return fareBasis;} public BigDecimal getRatePerKm(){return ratePerKm;} public BigDecimal getMaxAmount(){return maxAmount;} public String getConditions(){return conditions;} public boolean isActive(){return active;} public Instant getCreatedAt(){return createdAt;}
}
