package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TadaDaDurationResolution;
import in.gov.jci.hrms.dto.TadaLocalTourResolution;
import in.gov.jci.hrms.dto.TadaOutstationResolution;
import in.gov.jci.hrms.dto.TadaRoadResolution;
import in.gov.jci.hrms.dto.TadaJourneyResolution;
import in.gov.jci.hrms.dto.TravelClaimAccommodationDayCalculation;
import in.gov.jci.hrms.dto.TravelClaimCalculationResponse;
import in.gov.jci.hrms.dto.TravelClaimComponentTotals;
import in.gov.jci.hrms.dto.TravelClaimDayWiseDaCalculation;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegCalculation;
import in.gov.jci.hrms.dto.TravelClaimLocalTourDayCalculation;
import in.gov.jci.hrms.dto.TravelClaimRoadLegCalculation;
import in.gov.jci.hrms.dto.TravelClaimRoadLocalTourDetail;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.TravelClaimCalculationBlockedException;
import in.gov.jci.hrms.repository.TravelClaimCalculationSnapshotRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimOvernightStayRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * TA2: read-only, deterministic system calculation over TA1 facts ({@link TravelClaim}/
 * {@link TravelClaimJourneyLeg}/{@link TravelClaimOvernightStay}), using the shared
 * {@link TadaPolicyEligibilityResolver}. Never mutates TA1. Persists one new immutable
 * {@link TravelClaimCalculationSnapshot} row per call - never overwrites a prior version.
 *
 * <p>The claim row is locked (via the existing {@code TravelClaimRepository.findByIdForUpdate})
 * for the entire duration of {@link #calculateAndSnapshot}, held through reading legs/stays,
 * calculating, and saving the snapshot, all in one transaction - a journey leg cannot change out
 * from under a calculation in progress.
 */
@Service
public class TravelClaimCalculationService {

    private static final Set<String> AIR_RAIL_WATER = Set.of("AIR", "RAIL", "WATER");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final TravelClaimRepository claimRepository;
    private in.gov.jci.hrms.repository.GradeScaleMasterRepository externalEntitlementScales;
    @org.springframework.beans.factory.annotation.Autowired
    public void setExternalEntitlementScales(in.gov.jci.hrms.repository.GradeScaleMasterRepository scales) { this.externalEntitlementScales=scales; }

    private GradeScaleMaster entitlementScale(Employee employee) {
        if(employee.isExternalOfficer()) {
            return externalEntitlementScales == null ? null : externalEntitlementScales.findByScaleCode(employee.getExternalTadaScaleCode()).orElse(null);
        }
        return employee.getDesignation() == null ? null : employee.getDesignation().getGradeScale();
    }
    private final TravelClaimJourneyLegRepository legRepository;
    private final TravelClaimOvernightStayRepository stayRepository;
    private final TravelClaimCalculationSnapshotRepository snapshotRepository;
    private final TadaPolicyEligibilityResolver resolver;
    private final ObjectMapper objectMapper;
    private final TravelClassMasterService travelClasses;
    private final in.gov.jci.hrms.repository.TravelClaimDocumentRepository documents;

    public TravelClaimCalculationService(
            TravelClaimRepository claimRepository,
            TravelClaimJourneyLegRepository legRepository,
            TravelClaimOvernightStayRepository stayRepository,
            TravelClaimCalculationSnapshotRepository snapshotRepository,
            TadaPolicyEligibilityResolver resolver,
            ObjectMapper objectMapper, TravelClassMasterService travelClasses, in.gov.jci.hrms.repository.TravelClaimDocumentRepository documents) {
        this.claimRepository = claimRepository;
        this.legRepository = legRepository;
        this.stayRepository = stayRepository;
        this.snapshotRepository = snapshotRepository;
        this.resolver = resolver;
        this.objectMapper = objectMapper;
        this.travelClasses = travelClasses;
        this.documents = documents;
    }

    @Transactional
    public TravelClaimCalculationResponse calculateAndSnapshot(Long claimId, String employeeCode, String actorCode) {
        return calculateAndSnapshot(claimId, employeeCode, actorCode, false);
    }

    /** Called inside the journey edit transaction; incomplete drafts replace stale totals with flagged results. */
    @Transactional
    public TravelClaimCalculationResponse calculateDraftAndSnapshot(Long claimId, String employeeCode) {
        return calculateAndSnapshot(claimId, employeeCode, "automatic:" + employeeCode, true);
    }

    private TravelClaimCalculationResponse calculateAndSnapshot(Long claimId, String employeeCode, String actorCode, boolean allowIncompleteDraft) {
        // Lock FIRST, held for the whole method - a leg/stay cannot change mid-calculation.
        TravelClaim claim = claimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        requireOwnership(claim, employeeCode);

        List<TravelClaimJourneyLeg> legs = legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        List<TravelClaimOvernightStay> stays = stayRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);

        Calculation calc = new Calculation();
        Employee employee = claim.getEmployee();
        GradeScaleMaster gradeScale = entitlementScale(employee);
        if (gradeScale == null) {
            calc.hasIncompleteInput = true;
            calc.warnings.add("No Pay Scale is recorded for this employee; no TA/DA entitlement can be resolved.");
        } else {
            computeJourneyAndRoadLegs(calc, gradeScale, legs);

            TravelClaimDaySplitter.DaySplitResult split = TravelClaimDaySplitter.split(claim, legs, stays);
            if (split instanceof TravelClaimDaySplitter.DaySplitResult.MissingBoundaryTime missing) {
                if (!allowIncompleteDraft) throw new TravelClaimCalculationBlockedException(
                        "TA2 calculation for claim " + claimId + " cannot proceed: " + missing.message());
                calc.hasIncompleteInput = true;
                calc.warnings.add(missing.message());
            }
            List<TravelClaimDaySplitter.DayResult> days = split instanceof TravelClaimDaySplitter.DaySplitResult.Success success
                    ? success.days() : List.of();
            for (TravelClaimDaySplitter.DayResult day : days) {
                if (day.tourNature() == null) {
                    // Neither LOCAL_TOUR nor OUTSTATION could be determined for this day at all -
                    // flag it explicitly rather than silently skipping it in both branches below.
                    calc.hasIncompleteInput = true;
                    calc.warnings.add(day.incompleteReason() != null ? day.incompleteReason()
                            : "No tour nature could be determined for " + day.date());
                }
            }
            computeLocalTourDays(calc, gradeScale, legs, days);
            computeOutstationAndDaDays(calc, gradeScale, days);
            calc.accommodationAssessed = true;
            var accommodation = TravelAccommodationCalculator.calculate(stays,
                    (city, date) -> resolver.resolveOutstation(gradeScale, city, date),
                    stay -> documents.existsByClaim_IdAndCategoryAndStay_Id(claimId, "ACCOMMODATION_BILL", stay.getId()));
            calc.accommodationDays.addAll(accommodation.nights());
            calc.hasIncompleteInput |= accommodation.incomplete();
            calc.hasPolicyConfigurationGap |= accommodation.policyGap();
        }

        TravelClaimComponentTotals totals = aggregateTotals(calc);
        int nextVersion = snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claimId)
                .stream().findFirst().map(s -> s.getSnapshotVersion() + 1).orElse(1);

        TravelClaimCalculationSnapshot snapshot = buildSnapshotEntity(claim, nextVersion, calc, totals, actorCode, stays);
        snapshot = snapshotRepository.save(snapshot);

        return toResponse(snapshot, calc, totals);
    }

    @Transactional(readOnly = true)
    public List<TravelClaimCalculationResponse> history(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findById(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        requireOwnership(claim, employeeCode);
        return snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claimId)
                .stream().map(this::fromStoredSnapshot).toList();
    }

    private void requireOwnership(TravelClaim claim, String employeeCode) {
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " does not belong to employee " + employeeCode);
        }
    }

    // ---- Journey / Road (per leg) ----------------------------------------------------

    private void computeJourneyAndRoadLegs(Calculation calc, GradeScaleMaster gradeScale, List<TravelClaimJourneyLeg> legs) {
        for (TravelClaimJourneyLeg leg : legs) {
            boolean officeArranged = leg.isOfficeArranged();
            if (officeArranged) {
                calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(
                        leg.getId(), leg.getSequenceNo(), leg.getJourneyMode(), leg.getTravelCategory(),
                        "OFFICE_ARRANGED", "Office-arranged travel - no employee reimbursement", null, null, BigDecimal.ZERO));
                continue;
            }
            if (AIR_RAIL_WATER.contains(leg.getJourneyMode())) {
                computeJourneyLeg(calc, gradeScale, leg);
            } else if ("ROAD".equals(leg.getJourneyMode())) {
                computeRoadLeg(calc, gradeScale, leg);
            }
        }
    }

    private void computeJourneyLeg(Calculation calc, GradeScaleMaster gradeScale, TravelClaimJourneyLeg leg) {
        if (leg.getTravelCategory() == null) {
            calc.hasIncompleteInput = true;
            calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                    leg.getJourneyMode(), null, "UNRESOLVED", "travelCategory is required to resolve journey entitlement",
                    null, null, null));
            return;
        }
        TadaJourneyResolution res = resolver.resolveJourney(gradeScale, leg.getJourneyMode(), leg.getTravelCategory(), leg.getDepartureDate());
        if (res.state() == in.gov.jci.hrms.dto.TadaPolicyResolutionState.NON_ADMISSIBLE) {
            calc.hasNonAdmissibleItem = true;
            calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                    leg.getJourneyMode(), leg.getTravelCategory(), res.state().name(), res.reason(),
                    res.journeyRowId(), res.fareBasis(), BigDecimal.ZERO));
            return;
        }
        if (!res.resolvable()) {
            calc.hasPolicyConfigurationGap = true;
            calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                    leg.getJourneyMode(), leg.getTravelCategory(), res.state().name(), res.reason(), null, null, null));
            return;
        }
        TravelClassMasterService.Comparison classComparison = null;
        if ("RAIL".equals(leg.getJourneyMode()) || "AIR".equals(leg.getJourneyMode())) {
            classComparison = travelClasses.compare(leg.getJourneyMode(), leg.getTravelCategory(),
                    leg.getTravelClass(), res.classCode(), res.classLabel());
            if (!"WITHIN_ENTITLEMENT".equals(classComparison.state())) {
                calc.hasIncompleteInput = true;
                if ("UNRESOLVED".equals(classComparison.state())) calc.hasPolicyConfigurationGap = true;
                calc.warnings.add("Journey leg " + leg.getSequenceNo() + ": " + classComparison.reason());
                calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                        leg.getJourneyMode(), leg.getTravelCategory(), classComparison.state(), classComparison.reason(),
                        res.journeyRowId(), res.fareBasis(), null));
                return;
            }
        }
        String basis = res.fareBasis();
        if ("NOT_APPLICABLE".equals(basis)) {
            calc.hasNonAdmissibleItem = true;
            calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                    leg.getJourneyMode(), leg.getTravelCategory(), "NON_ADMISSIBLE",
                    "Not admissible for this Pay Scale", res.journeyRowId(), basis, BigDecimal.ZERO));
        } else if ("ACTUAL".equals(basis)) {
            if (leg.getFareAmount() == null) {
                calc.hasIncompleteInput = true;
                calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                        leg.getJourneyMode(), leg.getTravelCategory(), "UNRESOLVED",
                        "No fare amount recorded on this leg", res.journeyRowId(), basis, null));
            } else {
                BigDecimal amount = leg.getFareAmount();
                if (res.fareLimit() != null && amount.compareTo(res.fareLimit()) > 0) {
                    amount = res.fareLimit();
                }
                calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                        leg.getJourneyMode(), leg.getTravelCategory(), "RESOLVED", classComparison == null ? null : classComparison.reason(), res.journeyRowId(), basis, amount));
            }
        } else {
            calc.hasPolicyConfigurationGap = true;
            calc.journeyLegs.add(new TravelClaimJourneyLegCalculation(leg.getId(), leg.getSequenceNo(),
                    leg.getJourneyMode(), leg.getTravelCategory(), "POLICY_CONFIGURATION_GAP",
                    "Unrecognized fare_basis: " + basis, res.journeyRowId(), basis, null));
        }
    }

    private void computeRoadLeg(Calculation calc, GradeScaleMaster gradeScale, TravelClaimJourneyLeg leg) {
        if (leg.getRoadVehicleType() == null) {
            calc.hasIncompleteInput = true;
            calc.roadLegs.add(new TravelClaimRoadLegCalculation(leg.getId(), leg.getSequenceNo(), null,
                    "UNRESOLVED", "roadVehicleType is required to resolve road entitlement", null, null, null));
            return;
        }
        TadaRoadResolution res = resolver.resolveRoad(gradeScale, leg.getRoadVehicleType(), leg.getDepartureDate());
        if (res.state() == in.gov.jci.hrms.dto.TadaPolicyResolutionState.NON_ADMISSIBLE) {
            calc.hasNonAdmissibleItem = true;
            calc.roadLegs.add(new TravelClaimRoadLegCalculation(leg.getId(), leg.getSequenceNo(), leg.getRoadVehicleType(),
                    res.state().name(), res.reason(), res.roadRowId(), res.fareBasis(), BigDecimal.ZERO));
            return;
        }
        if (!res.resolvable()) {
            calc.hasPolicyConfigurationGap = true;
            calc.roadLegs.add(new TravelClaimRoadLegCalculation(leg.getId(), leg.getSequenceNo(), leg.getRoadVehicleType(),
                    res.state().name(), res.reason(), null, null, null));
            return;
        }
        if (TravelRoadSettlement.isTaxiOrAuto(leg)) {
            boolean billProvided = !leg.isSelfVehicleMileageClaim() && !"OWN_CAR".equals(leg.getRoadVehicleType())
                    && documents.existsByClaim_IdAndCategoryAndLeg_Id(leg.getClaim().getId(), "ROAD_TICKET", leg.getId());
            var road = TravelRoadSettlement.calculate(leg, res, billProvided);
            if (!"RESOLVED".equals(road.state()) || (leg.isActualFareClaim() && !billProvided)) calc.hasIncompleteInput = true;
            calc.roadLegs.add(road);
            return;
        }
        String basis = res.fareBasis();
        BigDecimal amount = null;
        String state = "RESOLVED";
        String reason = null;
        if (leg.isSelfVehicleMileageClaim()) {
            boolean ownCar = "CAR".equals(leg.getRoadVehicleType()) || "OWN_CAR".equals(leg.getRoadVehicleType());
            if (!"PER_KM".equals(basis) && !(ownCar && "ACTUAL_UP_TO_RATE_CEILING".equals(basis))) {
                calc.hasPolicyConfigurationGap = true;
                state = "POLICY_CONFIGURATION_GAP";
                reason = "Own Car requires the configured Taxi mileage rate; other self-owned vehicles require a PER_KM entitlement";
            } else if (leg.getDistanceKm() == null || res.ratePerKm() == null) {
                calc.hasIncompleteInput = true;
                state = "UNRESOLVED";
                reason = "distanceKm and a configured rate_per_km are required for a self-vehicle mileage claim";
            } else {
                // The employee does not enter a fare for own Bike/Car use. The admissible claim is
                // distance multiplied by the applicable policy rate (for example, ₹16/km where so configured).
                amount = leg.getDistanceKm().multiply(res.ratePerKm()).setScale(2, RoundingMode.HALF_UP);
            }
        } else if ("ACTUAL".equals(basis)) {
            if (leg.getFareAmount() == null) {
                calc.hasIncompleteInput = true;
                state = "UNRESOLVED";
                reason = "No fare amount recorded on this leg";
            } else {
                amount = leg.getFareAmount();
            }
        } else if ("ACTUAL_UP_TO_RATE_CEILING".equals(basis)) {
            if (leg.getFareAmount() == null || leg.getDistanceKm() == null || res.ratePerKm() == null) {
                calc.hasIncompleteInput = true;
                state = "UNRESOLVED";
                reason = "fareAmount, distanceKm and a configured rate_per_km are all required";
            } else {
                BigDecimal byRate = leg.getDistanceKm().multiply(res.ratePerKm()).setScale(2, RoundingMode.HALF_UP);
                amount = leg.getFareAmount().compareTo(byRate) < 0 ? leg.getFareAmount() : byRate;
            }
        } else {
            calc.hasPolicyConfigurationGap = true;
            state = "POLICY_CONFIGURATION_GAP";
            reason = "Unrecognized fare_basis: " + basis;
        }
        if (amount != null && res.maxAmount() != null && amount.compareTo(res.maxAmount()) > 0) {
            amount = res.maxAmount();
        }
        calc.roadLegs.add(new TravelClaimRoadLegCalculation(leg.getId(), leg.getSequenceNo(), leg.getRoadVehicleType(),
                state, reason, res.roadRowId(), basis, amount));
    }

    // ---- Local tour (per day) ---------------------------------------------------------

    private void computeLocalTourDays(Calculation calc, GradeScaleMaster gradeScale,
                                       List<TravelClaimJourneyLeg> legs, List<TravelClaimDaySplitter.DayResult> days) {
        for (TravelClaimDaySplitter.DayResult day : days) {
            if (!"LOCAL_TOUR".equals(day.tourNature())) {
                continue;
            }
            TadaLocalTourResolution res = resolver.resolveLocalTour(gradeScale, day.date());
            if (!res.resolvable()) {
                calc.hasPolicyConfigurationGap = true;
                calc.localTourDays.add(new TravelClaimLocalTourDayCalculation(
                        day.date(), res.state().name(), res.reason(), null, null, null, null, null));
                continue;
            }
            BigDecimal distance = sumDistanceForDate(legs, day.date());
            if (res.minimumDistanceKm() != null && (distance == null || distance.compareTo(res.minimumDistanceKm()) < 0)) {
                calc.hasNonAdmissibleItem = true;
                calc.localTourDays.add(new TravelClaimLocalTourDayCalculation(
                        day.date(), "NON_ADMISSIBLE", "Distance travelled does not meet the minimum local-tour distance",
                        res.localTourRowId(), res.minimumDistanceKm(), distance, res.dailyRate(), BigDecimal.ZERO));
                continue;
            }
            calc.localTourDays.add(new TravelClaimLocalTourDayCalculation(
                    day.date(), "RESOLVED", null, res.localTourRowId(), res.minimumDistanceKm(), distance,
                    res.dailyRate(), res.dailyRate()));
        }
    }

    private static BigDecimal sumDistanceForDate(List<TravelClaimJourneyLeg> legs, LocalDate date) {
        BigDecimal total = null;
        for (TravelClaimJourneyLeg leg : legs) {
            if (!date.isBefore(leg.getDepartureDate()) && !date.isAfter(leg.getArrivalDate()) && leg.getDistanceKm() != null) {
                total = total == null ? leg.getDistanceKm() : total.add(leg.getDistanceKm());
            }
        }
        return total;
    }

    // ---- Outstation accommodation + day-wise DA ----------------------------------------

    private void computeOutstationAndDaDays(Calculation calc, GradeScaleMaster gradeScale, List<TravelClaimDaySplitter.DayResult> days) {
        for (TravelClaimDaySplitter.DayResult day : days) {
            if (!"OUTSTATION".equals(day.tourNature())) {
                continue;
            }
            if (day.incompleteInput()) {
                calc.hasIncompleteInput = true;
                calc.dayWiseDa.add(new TravelClaimDayWiseDaCalculation(
                        day.date(), day.minutesAway(), day.tourNature(), day.cityCategory(), true, day.incompleteReason(),
                        "UNRESOLVED", day.incompleteReason(), null, null, null, null, false, null));
                continue;
            }

            TadaOutstationResolution outstation = resolver.resolveOutstation(gradeScale, day.cityCategory(), day.date());

            TadaDaDurationResolution duration = resolver.resolveDaDuration((int) day.minutesAway(), "OUTSTATION", day.date());
            computeDaDay(calc, day, outstation, duration);
        }
    }

    private void computeDaDay(Calculation calc, TravelClaimDaySplitter.DayResult day,
                               TadaOutstationResolution outstation, TadaDaDurationResolution duration) {
        if (!outstation.resolvable()) {
            calc.hasPolicyConfigurationGap = true;
            calc.dayWiseDa.add(new TravelClaimDayWiseDaCalculation(
                    day.date(), day.minutesAway(), day.tourNature(), day.cityCategory(), false, null,
                    outstation.state().name(), outstation.reason(), null, null, null, null, false, null));
            return;
        }
        if (!duration.resolvable()) {
            // UNRESOLVED (ambiguous/overlapping slabs) and POLICY_CONFIGURATION_GAP (the known
            // 3h/6h/8h boundary gaps) are both "policy doesn't cover this duration" outcomes.
            calc.hasPolicyConfigurationGap = true;
            calc.dayWiseDa.add(new TravelClaimDayWiseDaCalculation(
                    day.date(), day.minutesAway(), day.tourNature(), day.cityCategory(), false, null,
                    duration.state().name(), duration.reason(), null, null, null, null, false, null));
            return;
        }
        String basis = outstation.daBasis();
        if ("FIXED".equals(basis)) {
            BigDecimal amount = outstation.daAmount() == null ? null
                    : outstation.daAmount().multiply(duration.ratePercent()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            calc.dayWiseDa.add(new TravelClaimDayWiseDaCalculation(
                    day.date(), day.minutesAway(), day.tourNature(), day.cityCategory(), false, null,
                    "RESOLVED", null, duration.slabRowId(), basis, duration.ratePercent(), amount, false, null));
        } else if ("ACTUAL_UP_TO_CEILING".equals(basis)) {
            calc.hasAmountDeferredToTa3 = true;
            calc.dayWiseDa.add(new TravelClaimDayWiseDaCalculation(
                    day.date(), day.minutesAway(), day.tourNature(), day.cityCategory(), false,
                    "Actual confirmed DA amount required - amount pending TA3",
                    "RESOLVED", "Daily DA ceiling: " + outstation.daAmount(), duration.slabRowId(), basis,
                    duration.ratePercent(), null, true, outstation.daAmount()));
        } else {
            calc.hasPolicyConfigurationGap = true;
            calc.dayWiseDa.add(new TravelClaimDayWiseDaCalculation(
                    day.date(), day.minutesAway(), day.tourNature(), day.cityCategory(), false,
                    "Unrecognized da_basis: " + basis, "POLICY_CONFIGURATION_GAP", "Unrecognized da_basis: " + basis,
                    null, basis, duration.ratePercent(), null, false, null));
        }
    }

    // ---- Aggregation --------------------------------------------------------------------

    private TravelClaimComponentTotals aggregateTotals(Calculation calc) {
        BigDecimal journeyTotal = sumAmounts(calc.journeyLegs.stream().map(TravelClaimJourneyLegCalculation::eligibleAmount).toList());
        BigDecimal roadTotal = sumAmounts(calc.roadLegs.stream().map(TravelClaimRoadLegCalculation::eligibleAmount).toList());
        BigDecimal localTourTotal = sumAmounts(calc.localTourDays.stream().map(TravelClaimLocalTourDayCalculation::eligibleAmount).toList());
        BigDecimal accommodationTotal = calc.accommodationAssessed && calc.accommodationDays.isEmpty() ? BigDecimal.ZERO : sumAmounts(calc.accommodationDays.stream().map(TravelClaimAccommodationDayCalculation::eligibleAmount).toList());
        BigDecimal daTotal = sumAmounts(calc.dayWiseDa.stream().map(TravelClaimDayWiseDaCalculation::eligibleAmount).toList());

        // NOTE: deliberately not List.of(...) - it rejects null elements, and a null component
        // total (meaning "nothing computable," not "zero") is the normal, frequent case here.
        BigDecimal grand = null;
        for (BigDecimal component : new BigDecimal[] {journeyTotal, roadTotal, localTourTotal, accommodationTotal, daTotal}) {
            if (component != null) {
                grand = grand == null ? component : grand.add(component);
            }
        }
        return new TravelClaimComponentTotals(journeyTotal, roadTotal, localTourTotal, accommodationTotal, daTotal, grand);
    }

    private static BigDecimal sumAmounts(List<BigDecimal> amounts) {
        BigDecimal total = null;
        for (BigDecimal amount : amounts) {
            if (amount != null) {
                total = total == null ? amount : total.add(amount);
            }
        }
        return total;
    }

    // ---- Persistence / (de)serialization -------------------------------------------------

    private TravelClaimCalculationSnapshot buildSnapshotEntity(
            TravelClaim claim, int version, Calculation calc, TravelClaimComponentTotals totals, String actorCode, List<TravelClaimOvernightStay> stays) {
        TravelClaimCalculationSnapshot snapshot = new TravelClaimCalculationSnapshot();
        snapshot.setClaim(claim);
        snapshot.setSnapshotVersion(version);
        var grade=entitlementScale(claim.getEmployee());
        snapshot.setGradeScaleId(grade==null?null:grade.getId());
        if(claim.getTourStartDate()!=null) {
            var policy=resolver.resolveDaDuration(0,"OUTSTATION",claim.getTourStartDate());
            if(policy!=null) {snapshot.setPolicyId(policy.policyId());snapshot.setPolicyCode(policy.policyCode());snapshot.setPolicyVersion(policy.policyVersion());}
        }
        snapshot.setJourneyComponentTotal(totals.journeyTotal());
        snapshot.setRoadComponentTotal(totals.roadTotal());
        snapshot.setLocalTourComponentTotal(totals.localTourTotal());
        snapshot.setAccommodationComponentTotal(totals.accommodationTotal());
        snapshot.setDaComponentTotal(totals.daTotal());
        snapshot.setGrandTotal(totals.grandTotal());
        snapshot.setHasIncompleteInput(calc.hasIncompleteInput);
        snapshot.setHasPolicyConfigurationGap(calc.hasPolicyConfigurationGap);
        snapshot.setHasNonAdmissibleItem(calc.hasNonAdmissibleItem);
        snapshot.setHasAmountDeferredToTa3(calc.hasAmountDeferredToTa3);
        snapshot.setJourneyEligibilityDetail(toJson(calc.journeyLegs));
        snapshot.setRoadLocalTourDetail(toJson(new TravelClaimRoadLocalTourDetail(calc.roadLegs, calc.localTourDays)));
        snapshot.setAccommodationDetail(toJson(calc.accommodationDays));
        snapshot.setDayWiseDaDetail(toJson(calc.dayWiseDa));
        snapshot.setEmployeeContextSnapshot(toJson(buildEmployeeContext(claim, stays)));
        snapshot.setWarningsAndGaps(toJson(calc.warnings));
        snapshot.setCreatedBy(actorCode);
        return snapshot;
    }

    private LinkedHashMap<String, Object> buildEmployeeContext(TravelClaim claim, List<TravelClaimOvernightStay> stays) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        Employee employee = claim.getEmployee();
        m.put("employeeCode", employee.getEmployeeCode());
        m.put("roadInputFingerprint", TravelRoadSettlement.fingerprint(legRepository.findByClaim_IdOrderBySequenceNoAsc(claim.getId()),
                leg -> documents.existsByClaim_IdAndCategoryAndLeg_Id(claim.getId(), "ROAD_TICKET", leg.getId())));
        m.put("accommodationInputFingerprint", TravelAccommodationCalculator.fingerprint(stays,
                stay -> documents.existsByClaim_IdAndCategoryAndStay_Id(claim.getId(), "ACCOMMODATION_BILL", stay.getId())));
        var designation = employee.getDesignation();
        m.put("gradeScaleCode", employee.isExternalOfficer() ? employee.getExternalTadaScaleCode() : designation != null && designation.getGradeScale() != null ? designation.getGradeScale().getScaleCode() : null);
        var ro = employee.getRegionalOffice();
        m.put("postingCityClass", ro != null ? ro.getCityClass().name() : null);
        return m;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "null";
        }
    }

    private <T> T fromJson(String json, TypeReference<T> type) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception ex) {
            return null;
        }
    }

    private TravelClaimCalculationResponse toResponse(
            TravelClaimCalculationSnapshot snapshot, Calculation calc, TravelClaimComponentTotals totals) {
        return new TravelClaimCalculationResponse(
                snapshot.getId(), snapshot.getClaim().getId(), snapshot.getSnapshotVersion(),
                snapshot.getPolicyId(), snapshot.getPolicyCode(), snapshot.getPolicyVersion(),
                calc.journeyLegs, calc.roadLegs, calc.localTourDays, calc.accommodationDays, calc.dayWiseDa,
                totals, calc.hasIncompleteInput, calc.hasPolicyConfigurationGap, calc.hasNonAdmissibleItem,
                calc.hasAmountDeferredToTa3, calc.warnings, snapshot.getCreatedAt(), snapshot.getCreatedBy());
    }

    private TravelClaimCalculationResponse fromStoredSnapshot(TravelClaimCalculationSnapshot snapshot) {
        List<TravelClaimJourneyLegCalculation> journey = fromJson(snapshot.getJourneyEligibilityDetail(),
                new TypeReference<List<TravelClaimJourneyLegCalculation>>() {});
        TravelClaimRoadLocalTourDetail roadLocalTour = fromJson(snapshot.getRoadLocalTourDetail(),
                new TypeReference<TravelClaimRoadLocalTourDetail>() {});
        List<TravelClaimAccommodationDayCalculation> accommodation = fromJson(snapshot.getAccommodationDetail(),
                new TypeReference<List<TravelClaimAccommodationDayCalculation>>() {});
        List<TravelClaimDayWiseDaCalculation> dayWiseDa = fromJson(snapshot.getDayWiseDaDetail(),
                new TypeReference<List<TravelClaimDayWiseDaCalculation>>() {});
        List<String> warnings = fromJson(snapshot.getWarningsAndGaps(), new TypeReference<List<String>>() {});

        TravelClaimComponentTotals totals = new TravelClaimComponentTotals(
                snapshot.getJourneyComponentTotal(), snapshot.getRoadComponentTotal(), snapshot.getLocalTourComponentTotal(),
                snapshot.getAccommodationComponentTotal(), snapshot.getDaComponentTotal(), snapshot.getGrandTotal());

        return new TravelClaimCalculationResponse(
                snapshot.getId(), snapshot.getClaim().getId(), snapshot.getSnapshotVersion(),
                snapshot.getPolicyId(), snapshot.getPolicyCode(), snapshot.getPolicyVersion(),
                journey == null ? List.of() : journey,
                roadLocalTour == null ? List.of() : roadLocalTour.road(),
                roadLocalTour == null ? List.of() : roadLocalTour.localTour(),
                accommodation == null ? List.of() : accommodation,
                dayWiseDa == null ? List.of() : dayWiseDa,
                totals, snapshot.isHasIncompleteInput(), snapshot.isHasPolicyConfigurationGap(),
                snapshot.isHasNonAdmissibleItem(), snapshot.isHasAmountDeferredToTa3(),
                warnings == null ? List.of() : warnings, snapshot.getCreatedAt(), snapshot.getCreatedBy());
    }

    /** Mutable working accumulator for one {@code calculateAndSnapshot} call. */
    private static final class Calculation {
        final List<TravelClaimJourneyLegCalculation> journeyLegs = new ArrayList<>();
        final List<TravelClaimRoadLegCalculation> roadLegs = new ArrayList<>();
        final List<TravelClaimLocalTourDayCalculation> localTourDays = new ArrayList<>();
        final List<TravelClaimAccommodationDayCalculation> accommodationDays = new ArrayList<>();
        final List<TravelClaimDayWiseDaCalculation> dayWiseDa = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        boolean accommodationAssessed;
        boolean hasIncompleteInput;
        boolean hasPolicyConfigurationGap;
        boolean hasNonAdmissibleItem;
        boolean hasAmountDeferredToTa3;
    }
}
