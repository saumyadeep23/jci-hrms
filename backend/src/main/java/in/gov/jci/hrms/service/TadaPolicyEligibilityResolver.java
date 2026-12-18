package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaDaDurationResolution;
import in.gov.jci.hrms.dto.TadaJourneyResolution;
import in.gov.jci.hrms.dto.TadaLocalTourResolution;
import in.gov.jci.hrms.dto.TadaOutstationResolution;
import in.gov.jci.hrms.dto.TadaRoadResolution;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.TadaDaDurationSlab;
import in.gov.jci.hrms.entity.TadaLocalTourEntitlement;
import in.gov.jci.hrms.entity.TadaOutstationEntitlement;
import in.gov.jci.hrms.entity.TadaPolicy;
import in.gov.jci.hrms.entity.TadaRoadEntitlement;
import in.gov.jci.hrms.repository.TadaDaDurationSlabRepository;
import in.gov.jci.hrms.repository.TadaLocalTourEntitlementRepository;
import in.gov.jci.hrms.repository.TadaOutstationEntitlementRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import in.gov.jci.hrms.repository.TadaRoadEntitlementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Facade over the five authoritative TA/DA policy tables, exclusively — never {@code tada_rate_master}
 * (confirmed blank, never authoritative). Composes {@link TadaJourneyEntitlementAdapter} for journey
 * eligibility (output #1, reusing its Tour-scoped {@code resolveTour}); owns road/local-tour/
 * outstation/DA-duration resolution (outputs #2-#5) directly. Every method is fail-closed: it never
 * returns a bare, untraceable amount - only a {@code TadaPolicyResolution} carrying the source policy
 * row, policy header/period, and the business date used.
 *
 * <p>Shared by {@code TadaClaimService}'s legacy path (when applicable) and TA2's
 * {@code TravelClaimCalculationService}.
 */
@Service
@Transactional(readOnly = true)
public class TadaPolicyEligibilityResolver {

    private static final String AMBIGUOUS_POLICY = "Ambiguous effective Tour TA/DA policy";

    private final TadaPolicyRepository policyRepository;
    private final TadaRoadEntitlementRepository roadRepository;
    private final TadaLocalTourEntitlementRepository localTourRepository;
    private final TadaOutstationEntitlementRepository outstationRepository;
    private final TadaDaDurationSlabRepository durationSlabRepository;
    private final TadaJourneyEntitlementAdapter journeyEntitlementAdapter;

    public TadaPolicyEligibilityResolver(
            TadaPolicyRepository policyRepository,
            TadaRoadEntitlementRepository roadRepository,
            TadaLocalTourEntitlementRepository localTourRepository,
            TadaOutstationEntitlementRepository outstationRepository,
            TadaDaDurationSlabRepository durationSlabRepository,
            TadaJourneyEntitlementAdapter journeyEntitlementAdapter) {
        this.policyRepository = policyRepository;
        this.roadRepository = roadRepository;
        this.localTourRepository = localTourRepository;
        this.outstationRepository = outstationRepository;
        this.durationSlabRepository = durationSlabRepository;
        this.journeyEntitlementAdapter = journeyEntitlementAdapter;
    }

    /** Output #1 - delegates to {@link TadaJourneyEntitlementAdapter#resolveTour}. */
    public TadaJourneyResolution resolveJourney(GradeScaleMaster gradeScale, String journeyMode, String travelCategory, LocalDate businessDate) {
        return journeyEntitlementAdapter.resolveTour(gradeScale, journeyMode, travelCategory, businessDate);
    }

    /** Output #2 - road entitlement. */
    public TadaRoadResolution resolveRoad(GradeScaleMaster gradeScale, String vehicleType, LocalDate businessDate) {
        if (gradeScale == null) {
            return TadaRoadResolution.unresolved("No grade scale assigned to employee for the requested business date", businessDate);
        }
        if (vehicleType == null || vehicleType.isBlank()) {
            return TadaRoadResolution.unresolved("Vehicle type is required for road entitlement resolution", businessDate);
        }
        if (businessDate == null) {
            return TadaRoadResolution.unresolved("Business date is required for road entitlement resolution", businessDate);
        }

        List<TadaPolicy> policies = policyRepository.findActiveTourPoliciesAsOf(businessDate);
        if (policies.isEmpty()) {
            return TadaRoadResolution.notConfigured(businessDate);
        }
        if (policies.size() > 1) {
            return TadaRoadResolution.unresolved(AMBIGUOUS_POLICY, businessDate);
        }
        TadaPolicy policy = policies.get(0);

        List<TadaRoadEntitlement> rows = roadRepository.findByPolicy_IdAndGradeScale_IdAndVehicleTypeAndActiveTrue(
                policy.getId(), gradeScale.getId(), ("CAR".equals(vehicleType) || "OWN_CAR".equals(vehicleType)) ? "TAXI" : vehicleType);
        if (rows.isEmpty()) {
            return TadaRoadResolution.unresolved("No road entitlement configured for Pay Scale " + gradeScale.getScaleCode()
                    + ", vehicle type " + vehicleType + " under policy " + policy.getPolicyCode(), businessDate);
        }
        if (rows.size() > 1) {
            return TadaRoadResolution.unresolved("Overlapping road entitlement rows for Pay Scale " + gradeScale.getScaleCode()
                    + ", vehicle type " + vehicleType + " - data integrity issue", businessDate);
        }
        TadaRoadEntitlement row = rows.get(0);
        if (!row.isAdmissible()) {
            return TadaRoadResolution.nonAdmissible(policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                    policy.getEffectiveFrom(), policy.getEffectiveTo(), row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                    vehicleType, businessDate);
        }
        return TadaRoadResolution.resolved(policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                policy.getEffectiveFrom(), policy.getEffectiveTo(), row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                vehicleType, row.getFareBasis(), row.getRatePerKm(), row.getMaxAmount(), row.getConditions(), businessDate);
    }

    /** Output #3 - local-tour entitlement. */
    public TadaLocalTourResolution resolveLocalTour(GradeScaleMaster gradeScale, LocalDate businessDate) {
        if (gradeScale == null) {
            return TadaLocalTourResolution.unresolved("No grade scale assigned to employee for the requested business date", businessDate);
        }
        if (businessDate == null) {
            return TadaLocalTourResolution.unresolved("Business date is required for local tour entitlement resolution", businessDate);
        }

        List<TadaPolicy> policies = policyRepository.findActiveTourPoliciesAsOf(businessDate);
        if (policies.isEmpty()) {
            return TadaLocalTourResolution.notConfigured(businessDate);
        }
        if (policies.size() > 1) {
            return TadaLocalTourResolution.unresolved(AMBIGUOUS_POLICY, businessDate);
        }
        TadaPolicy policy = policies.get(0);

        List<TadaLocalTourEntitlement> rows = localTourRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(policy.getId(), gradeScale.getId());
        if (rows.isEmpty()) {
            return TadaLocalTourResolution.unresolved("No local tour entitlement configured for Pay Scale " + gradeScale.getScaleCode()
                    + " under policy " + policy.getPolicyCode(), businessDate);
        }
        if (rows.size() > 1) {
            return TadaLocalTourResolution.unresolved("Overlapping local tour entitlement rows for Pay Scale " + gradeScale.getScaleCode()
                    + " - data integrity issue", businessDate);
        }
        TadaLocalTourEntitlement row = rows.get(0);
        return TadaLocalTourResolution.resolved(policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                policy.getEffectiveFrom(), policy.getEffectiveTo(), row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                row.getMinimumDistanceKm(), row.getRateBasis(), row.getDailyRate(), row.getConditions(), businessDate);
    }

    /** Output #4 - raw outstation entitlement row; basis interpretation happens in TA2. */
    public TadaOutstationResolution resolveOutstation(GradeScaleMaster gradeScale, String cityCategory, LocalDate businessDate) {
        if (gradeScale == null) {
            return TadaOutstationResolution.unresolved("No grade scale assigned to employee for the requested business date", businessDate);
        }
        if (cityCategory == null || cityCategory.isBlank()) {
            return TadaOutstationResolution.unresolved("City category is required for outstation entitlement resolution", businessDate);
        }
        if (businessDate == null) {
            return TadaOutstationResolution.unresolved("Business date is required for outstation entitlement resolution", businessDate);
        }

        List<TadaPolicy> policies = policyRepository.findActiveTourPoliciesAsOf(businessDate);
        if (policies.isEmpty()) {
            return TadaOutstationResolution.notConfigured(businessDate);
        }
        if (policies.size() > 1) {
            return TadaOutstationResolution.unresolved(AMBIGUOUS_POLICY, businessDate);
        }
        TadaPolicy policy = policies.get(0);

        List<TadaOutstationEntitlement> rows = outstationRepository.findByPolicy_IdAndGradeScale_IdAndCityCategoryAndActiveTrue(
                policy.getId(), gradeScale.getId(), cityCategory);
        if (rows.isEmpty()) {
            return TadaOutstationResolution.unresolved("No outstation entitlement configured for Pay Scale " + gradeScale.getScaleCode()
                    + ", city category " + cityCategory + " under policy " + policy.getPolicyCode(), businessDate);
        }
        if (rows.size() > 1) {
            return TadaOutstationResolution.unresolved("Overlapping outstation entitlement rows for Pay Scale " + gradeScale.getScaleCode()
                    + ", city category " + cityCategory + " - data integrity issue", businessDate);
        }
        TadaOutstationEntitlement row = rows.get(0);
        return TadaOutstationResolution.resolved(policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                policy.getEffectiveFrom(), policy.getEffectiveTo(), row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                cityCategory, row.getRoomRentBasis(), row.getRoomRentAmount(), row.getDaBasis(), row.getDaAmount(),
                row.getConditions(), businessDate);
    }

    /**
     * Output #5 - DA duration-slab match. {@code applicableTo} is "OUTSTATION" for this task;
     * LOCAL_TOUR days never call this (they use the flat {@code daily_rate} from
     * {@link #resolveLocalTour}, never a duration slab).
     */
    public TadaDaDurationResolution resolveDaDuration(int durationMinutes, String applicableTo, LocalDate businessDate) {
        if (applicableTo == null || applicableTo.isBlank()) {
            return TadaDaDurationResolution.unresolved("Applicable-to context is required for DA duration resolution", durationMinutes, businessDate);
        }
        if (businessDate == null) {
            return TadaDaDurationResolution.unresolved("Business date is required for DA duration resolution", durationMinutes, businessDate);
        }

        List<TadaPolicy> policies = policyRepository.findActiveTourPoliciesAsOf(businessDate);
        if (policies.isEmpty()) {
            return TadaDaDurationResolution.notConfigured(durationMinutes, businessDate);
        }
        if (policies.size() > 1) {
            return TadaDaDurationResolution.unresolved(AMBIGUOUS_POLICY, durationMinutes, businessDate);
        }
        TadaPolicy policy = policies.get(0);

        List<TadaDaDurationSlab> candidates = durationSlabRepository.findByPolicy_IdAndActiveTrue(policy.getId()).stream()
                .filter(s -> applicableTo.equals(s.getApplicableTo()) || "BOTH".equals(s.getApplicableTo()))
                .filter(s -> matchesDuration(s, durationMinutes))
                .toList();

        if (candidates.isEmpty()) {
            return TadaDaDurationResolution.policyConfigurationGap(
                    "No DA duration slab configured for " + durationMinutes + " minutes (" + applicableTo
                            + ") under policy " + policy.getPolicyCode() + " - a known boundary gap in the stored policy rows",
                    durationMinutes, businessDate);
        }
        if (candidates.size() > 1) {
            return TadaDaDurationResolution.unresolved("Overlapping DA duration slabs for " + durationMinutes
                    + " minutes (" + applicableTo + ") - data integrity issue", durationMinutes, businessDate);
        }
        TadaDaDurationSlab slab = candidates.get(0);
        return TadaDaDurationResolution.resolved(policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                policy.getEffectiveFrom(), policy.getEffectiveTo(), slab.getId(), slab.getApplicableTo(),
                slab.getMinMinutes(), slab.isMinInclusive(), slab.getMaxMinutes(), slab.isMaxInclusive(),
                slab.getRatePercent(), slab.getSourceCondition(), durationMinutes, businessDate);
    }

    private static boolean matchesDuration(TadaDaDurationSlab slab, int minutes) {
        if (slab.getMinMinutes() != null) {
            boolean ok = slab.isMinInclusive() ? minutes >= slab.getMinMinutes() : minutes > slab.getMinMinutes();
            if (!ok) {
                return false;
            }
        }
        if (slab.getMaxMinutes() != null) {
            boolean ok = slab.isMaxInclusive() ? minutes <= slab.getMaxMinutes() : minutes < slab.getMaxMinutes();
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
