package in.gov.jci.hrms.dto;
import java.math.BigDecimal; import java.time.Instant; import java.util.List;
/** Read-only authoritative TA/DA policy catalog. Policy effective dates come from its header. */
public record TadaPolicyRuleCatalogResponse(Long policyId, String policyCode, String policyName, String effectiveFrom, String effectiveTo,
 List<DurationRule> durationRules, List<LocalTourRule> localTourRules, List<OutstationRule> outstationRules, List<RoadRule> roadRules, List<TadaJourneyEntitlementResponse> journeyRules) {
 public record DurationRule(Long id,String applicableTo,Integer minMinutes,boolean minInclusive,Integer maxMinutes,boolean maxInclusive,BigDecimal ratePercent,String sourceCondition,boolean active,Instant createdAt){}
 public record LocalTourRule(Long id,Long gradeScaleId,String scaleCode,BigDecimal minimumDistanceKm,String rateBasis,BigDecimal dailyRate,String conditions,boolean active,Instant createdAt){}
 public record OutstationRule(Long id,Long gradeScaleId,String scaleCode,String cityCategory,String roomRentBasis,BigDecimal roomRentAmount,String daBasis,BigDecimal daAmount,String conditions,boolean active,Instant createdAt){}
 public record RoadRule(Long id,Long gradeScaleId,String scaleCode,String vehicleType,boolean admissible,String fareBasis,BigDecimal ratePerKm,BigDecimal maxAmount,String conditions,boolean active,Instant createdAt){}
}
