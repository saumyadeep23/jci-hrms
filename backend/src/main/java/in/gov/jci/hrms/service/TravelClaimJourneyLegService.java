package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegResponse;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import in.gov.jci.hrms.entity.TravelClaimTourLocation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.TravelClaimActionRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import in.gov.jci.hrms.repository.TravelClaimTourLocationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Manages the Journey Event Log (Step 1A) - a repeatable 1:N travel-leg register on a
 * {@link TravelClaim}. Modeled on {@code LtcJourneyLegService}, minus TA/DA entitlement
 * resolution (added in TA2, once the eligibility engine is wired in).
 *
 * <p>Legs are mutable only while the parent claim is DRAFT or RETURNED_FOR_CORRECTION. Chronology
 * is validated across legs' departure dates, and each leg's own arrival must not precede its
 * departure. Legs must fall within the claim's approved tour period unless an authorised
 * exception is recorded on the leg itself (spec: "unless an authorised exception is recorded").
 */
@Service
public class TravelClaimJourneyLegService {

    /** The persisted {@code road_vehicle_type} codes that represent a self-owned vehicle (matches the
     * employee portal's "Self vehicle" checkbox mapping: Bike -> OWN_TWO_WHEELER, Car -> OWN_CAR). A
     * cross-check only - {@code selfVehicleMileageClaim} is never derived from this set, only validated
     * against it. */
    private static final Set<String> SELF_VEHICLE_ROAD_TYPES = Set.of("BIKE", "CAR");
    private static final Set<String> ROAD_VEHICLE_TYPES = Set.of("BIKE", "AUTO", "CAR", "TAXI", "BUS");

    private final TravelClassMasterService travelClasses;
    private final TravelClaimCalculationService calculations;
    private final TravelClaimRepository claimRepository;
    private final TravelClaimJourneyLegRepository legRepository;
    private final TravelClaimActionRepository actionRepository;
    private final TravelClaimTourLocationRepository locationRepository;

    public TravelClaimJourneyLegService(
            TravelClaimRepository claimRepository,
            TravelClaimJourneyLegRepository legRepository,
            TravelClaimActionRepository actionRepository,
            TravelClaimTourLocationRepository locationRepository, TravelClassMasterService travelClasses,
            TravelClaimCalculationService calculations) {
        this.calculations = calculations;
        this.travelClasses = travelClasses;
        this.claimRepository = claimRepository;
        this.legRepository = legRepository;
        this.actionRepository = actionRepository;
        this.locationRepository = locationRepository;
    }

    @Transactional(readOnly = true)
    public List<TravelClaimJourneyLegResponse> listLegs(Long claimId) {
        return legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId)
                .stream().map(TravelClaimJourneyLegResponse::from).toList();
    }

    @Transactional
    public List<TravelClaimJourneyLegResponse> addLeg(Long claimId, String employeeCode, TravelClaimJourneyLegRequest req) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        validateLegFields(req);

        List<TravelClaimJourneyLeg> existing = legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        if (existing.isEmpty() && claim.getTourStartDate() != null
                && !req.departureDate().isEqual(claim.getTourStartDate())) {
            throw new BusinessRuleViolationException(
                    "The initial journey leg must depart on the approved tour start date " + claim.getTourStartDate());
        }
        if (!existing.isEmpty()) {
            TravelClaimJourneyLeg last = existing.get(existing.size() - 1);
            if (req.departureDate().isBefore(last.getDepartureDate())) {
                throw new BusinessRuleViolationException(
                        "Journey leg departure date " + req.departureDate()
                                + " is earlier than the previous leg's departure date " + last.getDepartureDate()
                                + " - legs must be in chronological order");
            }
            validateStartsAfterPreviousLeg(last, req);
        }
        validateTourPeriod(claim, req.departureDate(), req.arrivalDate(),
                Boolean.TRUE.equals(req.outOfTourException()), req.outOfTourExceptionReason());

        int nextSeq = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getSequenceNo() + 1;

        TravelClaimJourneyLeg leg = new TravelClaimJourneyLeg();
        leg.setClaim(claim);
        leg.setSequenceNo(nextSeq);
        applyFields(leg, req);
        legRepository.save(leg);
        recordAction(claim, TravelClaimActionType.JOURNEY_LEG_ADD,
                "Added leg " + nextSeq + ": " + req.departureStation() + " -> " + req.arrivalStation());

        syncClaimJourneySummary(claim);
        legRepository.flush();
        calculations.calculateDraftAndSnapshot(claimId, employeeCode);
        return listLegs(claimId);
    }

    @Transactional
    public List<TravelClaimJourneyLegResponse> updateLeg(
            Long claimId, Long legId, String employeeCode, TravelClaimJourneyLegRequest req) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        TravelClaimJourneyLeg leg = legRepository.findByIdAndClaim_Id(legId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Journey leg " + legId + " not found on claim " + claimId));
        validateLegFields(req);

        List<TravelClaimJourneyLeg> all = legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        int idx = indexOfLeg(all, legId);
        if (idx == 0 && claim.getTourStartDate() != null
                && !req.departureDate().isEqual(claim.getTourStartDate())) {
            throw new BusinessRuleViolationException(
                    "The initial journey leg must depart on the approved tour start date " + claim.getTourStartDate());
        }
        if (idx > 0 && req.departureDate().isBefore(all.get(idx - 1).getDepartureDate())) {
            throw new BusinessRuleViolationException(
                    "Journey leg departure date " + req.departureDate()
                            + " is earlier than the preceding leg's departure date");
        }
        if (idx > 0) {
            validateStartsAfterPreviousLeg(all.get(idx - 1), req);
        }
        if (idx < all.size() - 1 && req.departureDate().isAfter(all.get(idx + 1).getDepartureDate())) {
            throw new BusinessRuleViolationException(
                    "Journey leg departure date " + req.departureDate()
                            + " is later than the following leg's departure date");
        }
        validateTourPeriod(claim, req.departureDate(), req.arrivalDate(),
                Boolean.TRUE.equals(req.outOfTourException()), req.outOfTourExceptionReason());

        applyFields(leg, req);
        leg.setUpdatedAt(Instant.now());
        legRepository.save(leg);
        recordAction(claim, TravelClaimActionType.JOURNEY_LEG_UPDATE, "Updated leg " + leg.getSequenceNo());

        syncClaimJourneySummary(claim);
        legRepository.flush();
        calculations.calculateDraftAndSnapshot(claimId, employeeCode);
        return listLegs(claimId);
    }

    @Transactional
    public List<TravelClaimJourneyLegResponse> removeLeg(Long claimId, Long legId, String employeeCode) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        TravelClaimJourneyLeg leg = legRepository.findByIdAndClaim_Id(legId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Journey leg " + legId + " not found on claim " + claimId));
        int removedSeq = leg.getSequenceNo();
        legRepository.delete(leg);
        legRepository.flush();
        recordAction(claim, TravelClaimActionType.JOURNEY_LEG_REMOVE, "Removed leg " + removedSeq);

        syncClaimJourneySummary(claim);
        legRepository.flush();
        calculations.calculateDraftAndSnapshot(claimId, employeeCode);
        return listLegs(claimId);
    }

    /**
     * Explicit reorder: {@code orderedLegIds} must contain exactly the claim's current leg IDs, in
     * the desired new order. Two-phase renumbering avoids transient collisions with the
     * (claim_id, sequence_no) uniqueness constraint. Rejected if the resulting departure-date order
     * would no longer be chronological.
     */
    @Transactional
    public List<TravelClaimJourneyLegResponse> reorderLegs(
            Long claimId, String employeeCode, List<Long> orderedLegIds) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        List<TravelClaimJourneyLeg> current = legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);

        Set<Long> currentIds = current.stream().map(TravelClaimJourneyLeg::getId).collect(java.util.stream.Collectors.toSet());
        Set<Long> requestedIds = Set.copyOf(orderedLegIds);
        if (!currentIds.equals(requestedIds) || orderedLegIds.size() != current.size()) {
            throw new BusinessRuleViolationException(
                    "Reorder must include exactly the claim's current journey legs, each exactly once");
        }

        java.util.Map<Long, TravelClaimJourneyLeg> byId = current.stream()
                .collect(java.util.stream.Collectors.toMap(TravelClaimJourneyLeg::getId, l -> l));
        List<TravelClaimJourneyLeg> newOrder = orderedLegIds.stream().map(byId::get).toList();

        for (int i = 1; i < newOrder.size(); i++) {
            if (newOrder.get(i).getDepartureDate().isBefore(newOrder.get(i - 1).getDepartureDate())) {
                throw new BusinessRuleViolationException(
                        "Requested order is not chronological: leg departing " + newOrder.get(i).getDepartureDate()
                                + " would follow a leg departing " + newOrder.get(i - 1).getDepartureDate());
            }
        }

        for (int i = 0; i < newOrder.size(); i++) {
            newOrder.get(i).setSequenceNo(-(i + 1));
        }
        legRepository.saveAll(newOrder);
        legRepository.flush();

        for (int i = 0; i < newOrder.size(); i++) {
            newOrder.get(i).setSequenceNo(i + 1);
        }
        legRepository.saveAll(newOrder);
        legRepository.flush();

        syncClaimJourneySummary(claim);
        legRepository.flush();
        calculations.calculateDraftAndSnapshot(claimId, employeeCode);
        return listLegs(claimId);
    }

    // ---- Validation -----------------------------------------------------------

    private void validateLegFields(TravelClaimJourneyLegRequest req) {
        if (req.departureStation() == null || req.departureStation().isBlank()) {
            throw new BusinessRuleViolationException("Journey leg departure station is required");
        }
        if (req.arrivalStation() == null || req.arrivalStation().isBlank()) {
            throw new BusinessRuleViolationException("Journey leg arrival station is required");
        }
        if (req.departureDate() == null) {
            throw new BusinessRuleViolationException("Journey leg departure date is required");
        }
        if (req.arrivalDate() == null) {
            throw new BusinessRuleViolationException("Journey leg arrival date is required");
        }
        if (req.journeyMode() == null || req.journeyMode().isBlank()) {
            throw new BusinessRuleViolationException("Journey leg mode is required");
        }
        Set<String> validModes = Set.of("AIR", "RAIL", "ROAD", "WATER");
        if (!validModes.contains(req.journeyMode())) {
            throw new BusinessRuleViolationException(
                    "Journey mode must be one of AIR, RAIL, ROAD, WATER");
        }
        if (req.arrivalDate().isBefore(req.departureDate())) {
            throw new BusinessRuleViolationException("Journey leg arrival date cannot be before its departure date");
        }
        if (req.departureTime() == null || req.arrivalTime() == null) {
            throw new BusinessRuleViolationException("Journey leg departure and arrival times are required");
        }
        if (!LocalDateTime.of(req.arrivalDate(), req.arrivalTime())
                .isAfter(LocalDateTime.of(req.departureDate(), req.departureTime()))) {
            throw new BusinessRuleViolationException("Journey leg arrival date/time must be later than its departure date/time");
        }
        if ("RAIL".equals(req.journeyMode()) || "AIR".equals(req.journeyMode())) {
            String group = req.travelCategory();
            if (travelClasses.find(travelClasses.list(), req.journeyMode(), group, req.travelClass()) == null) {
                throw new BusinessRuleViolationException("Select an active travel class for the selected mode and category");
            }
        }
        boolean officeArranged = Boolean.TRUE.equals(req.officeArranged());
        boolean taxiOrAuto = "ROAD".equals(req.journeyMode()) && java.util.Set.of("CAR", "TAXI", "AUTO").contains(req.roadVehicleType() == null ? "" : req.roadVehicleType());
        if (taxiOrAuto && !officeArranged && (req.distanceKm() == null || req.distanceKm().signum() <= 0)) {
            throw new BusinessRuleViolationException("Taxi, Auto and Own Car reimbursement requires a positive distance");
        }
        if (req.fareAmount() != null && req.fareAmount().signum() < 0) throw new BusinessRuleViolationException("Fare cannot be negative");
        if (Boolean.TRUE.equals(req.actualFareClaim()) && (!taxiOrAuto || officeArranged || Boolean.TRUE.equals(req.selfVehicleMileageClaim())
                || req.fareAmount() == null || req.fareAmount().signum() <= 0)) {
            throw new BusinessRuleViolationException("An actual Taxi/Auto fare request requires an employee-paid positive fare; own vehicles and office transport cannot claim actual fare");
        }

        if (officeArranged && req.fareAmount() != null) {
            throw new BusinessRuleViolationException(
                    "Fare amount must not be entered when booking or transport is arranged by office");
        }
        if ("ROAD".equals(req.journeyMode())) {
            if (req.travelClass() != null || req.travelCategory() != null) {
                throw new BusinessRuleViolationException("ROAD journey legs do not accept travel class or category");
            }
            if (!ROAD_VEHICLE_TYPES.contains(req.roadVehicleType())) {
                throw new BusinessRuleViolationException("ROAD journey requires vehicle type Bike, Auto, Car, or Bus");
            }
            if (officeArranged && (req.ticketOrReceiptNumber() != null || req.fareAmount() != null)) {
                throw new BusinessRuleViolationException("Office-arranged Road transport has no employee ticket/PNR or fare claim");
            }
        } else if (officeArranged && ("AIR".equals(req.journeyMode()) || "RAIL".equals(req.journeyMode()))
                && (req.ticketOrReceiptNumber() == null || req.ticketOrReceiptNumber().isBlank())) {
            throw new BusinessRuleViolationException("Office-arranged Air/Rail travel requires ticket or PNR number");
        }
        if (Boolean.TRUE.equals(req.outOfTourException())
                && (req.outOfTourExceptionReason() == null || req.outOfTourExceptionReason().isBlank())) {
            throw new BusinessRuleViolationException(
                    "outOfTourExceptionReason is required when outOfTourException is set");
        }
        if (req.tourLocationCityCategory() != null) {
            throw new BusinessRuleViolationException(
                    "tourLocationCityCategory cannot be set directly - it is derived from the linked Tour Location");
        }
        if (Boolean.TRUE.equals(req.selfVehicleMileageClaim())) {
            if (!"ROAD".equals(req.journeyMode())) {
                throw new BusinessRuleViolationException("selfVehicleMileageClaim can only be set on a ROAD journey leg");
            }
            if (!SELF_VEHICLE_ROAD_TYPES.contains(req.roadVehicleType())) {
                throw new BusinessRuleViolationException(
                        "selfVehicleMileageClaim requires roadVehicleType Bike or Car");
            }
            if (Boolean.TRUE.equals(req.officeArranged())) {
                throw new BusinessRuleViolationException(
                        "An office-arranged Road leg cannot also be a self-vehicle mileage claim");
            }
            if (req.distanceKm() == null || req.distanceKm().signum() <= 0) {
                throw new BusinessRuleViolationException("A self-vehicle mileage claim requires a positive distanceKm");
            }
            if (req.ticketOrReceiptNumber() != null || req.fareAmount() != null) {
                throw new BusinessRuleViolationException("A self-vehicle mileage claim cannot include ticket/PNR or fare amount");
            }
        }
    }

    private void validateStartsAfterPreviousLeg(TravelClaimJourneyLeg previous, TravelClaimJourneyLegRequest req) {
        if (previous.getArrivalTime() == null || req.departureTime() == null) {
            return;
        }
        LocalDateTime previousArrival = LocalDateTime.of(previous.getArrivalDate(), previous.getArrivalTime());
        LocalDateTime nextDeparture = LocalDateTime.of(req.departureDate(), req.departureTime());
        if (!nextDeparture.isAfter(previousArrival)) {
            throw new BusinessRuleViolationException(
                    "Journey leg departure must be later than the preceding leg's arrival ("
                            + previous.getArrivalDate() + " " + previous.getArrivalTime() + ")");
        }
    }


    private void validateTourPeriod(TravelClaim claim, LocalDate departureDate, LocalDate arrivalDate,
                                     boolean exceptionClaimed, String exceptionReason) {
        if (claim.getTourStartDate() == null || claim.getTourEndDate() == null) {
            return; // tour period not yet captured on the claim (Step 1 still in progress)
        }
        boolean withinPeriod = !departureDate.isBefore(claim.getTourStartDate())
                && !arrivalDate.isAfter(claim.getTourEndDate());
        if (withinPeriod) {
            return;
        }
        if (exceptionClaimed && exceptionReason != null && !exceptionReason.isBlank()) {
            return;
        }
        throw new BusinessRuleViolationException(
                "Journey leg (" + departureDate + " - " + arrivalDate + ") falls outside the approved tour period "
                        + claim.getTourStartDate() + " - " + claim.getTourEndDate()
                        + "; record an authorised exception to proceed");
    }

    // ---- Helpers ----------------------------------------------------------------

    private void applyFields(TravelClaimJourneyLeg leg, TravelClaimJourneyLegRequest req) {
        leg.setDepartureStation(req.departureStation());
        leg.setDepartureDate(req.departureDate());
        leg.setDepartureTime(req.departureTime());
        leg.setArrivalStation(req.arrivalStation());
        leg.setArrivalDate(req.arrivalDate());
        leg.setArrivalTime(req.arrivalTime());
        leg.setJourneyMode(req.journeyMode());
        leg.setTravelClass(("RAIL".equals(req.journeyMode()) || "AIR".equals(req.journeyMode()))
                ? TravelClassMasterService.classCode(req.journeyMode(), req.travelCategory(), req.travelClass()) : req.travelClass());
        leg.setDistanceKm(req.distanceKm());
        leg.setTicketOrReceiptNumber(req.ticketOrReceiptNumber());
        leg.setFareAmount(req.fareAmount());
        leg.setActualFareClaim(Boolean.TRUE.equals(req.actualFareClaim()));
        // Legacy rate fields are retained for historical rows only; new claims never accept them.
        leg.setOrdinaryRoadMileageRate(null);
        leg.setAdmissibleRoadMileageRate(null);
        leg.setRailConnected(req.railConnected());
        leg.setOfficeArranged(Boolean.TRUE.equals(req.officeArranged()));
        leg.setNonReimbursableReason(req.nonReimbursableReason());
        leg.setOutOfTourException(Boolean.TRUE.equals(req.outOfTourException()));
        leg.setOutOfTourExceptionReason(req.outOfTourExceptionReason());
        leg.setPurpose(req.purpose());
        leg.setRemarks(req.remarks());
        // tourNature is claim-level from V214. Do not overwrite historical leg values.
        leg.setTravelCategory("RAIL".equals(req.journeyMode()) ? TravelClassMasterService.category(req.travelCategory()) : req.travelCategory());
        leg.setRoadVehicleType(req.roadVehicleType());
        // tourLocationCityCategory is never written for new edits - it is a legacy column retained
        // only for historical rows. The canonical city class comes solely from the linked Tour Location.
        leg.setTourLocation(resolveTourLocation(leg.getClaim().getId(), req.tourLocationId()));
        leg.setSelfVehicleMileageClaim(Boolean.TRUE.equals(req.selfVehicleMileageClaim()));
    }

    /** Resolves a tourLocationId strictly against the same claim and only if the location is active. */
    private TravelClaimTourLocation resolveTourLocation(Long claimId, Long tourLocationId) {
        if (tourLocationId == null) {
            return null;
        }
        return locationRepository.findByIdAndClaim_IdAndActiveTrue(tourLocationId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Tour location " + tourLocationId + " is not a valid active location on this claim"));
    }

    private void syncClaimJourneySummary(TravelClaim claim) {
        List<TravelClaimJourneyLeg> legs = legRepository.findByClaim_IdOrderBySequenceNoAsc(claim.getId());
        if (legs.isEmpty()) {
            claim.setFromStation(null);
            claim.setToStation(null);
            claim.setTravelMode(null);
            claimRepository.save(claim);
            return;
        }

        TravelClaimJourneyLeg first = legs.get(0);
        TravelClaimJourneyLeg last = legs.get(legs.size() - 1);
        claim.setFromStation(first.getDepartureStation());
        claim.setToStation(last.getArrivalStation());

        boolean singleMode = legs.stream().map(TravelClaimJourneyLeg::getJourneyMode).distinct().count() == 1;
        claim.setTravelMode(singleMode ? first.getJourneyMode() : "MULTI_MODAL");
        claimRepository.save(claim);
    }

    private void recordAction(TravelClaim claim, TravelClaimActionType actionType, String detail) {
        TravelClaimAction action = new TravelClaimAction();
        action.setClaim(claim);
        action.setActionType(actionType);
        action.setActorEmployeeId(claim.getEmployee().getId());
        action.setActorEmployeeCode(claim.getEmployeeCode());
        action.setFromStatus(claim.getStatus());
        action.setToStatus(claim.getStatus());
        action.setActionReason(detail);
        actionRepository.save(action);
    }

    private int indexOfLeg(List<TravelClaimJourneyLeg> legs, Long legId) {
        for (int i = 0; i < legs.size(); i++) {
            if (legs.get(i).getId().equals(legId)) return i;
        }
        throw new BusinessRuleViolationException("Journey leg " + legId + " not found in sequence");
    }

    private TravelClaim requireOwnedEditableClaim(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " does not belong to employee " + employeeCode);
        }
        if (claim.getStatus() != TravelClaimStatus.DRAFT
                && claim.getStatus() != TravelClaimStatus.RETURNED_FOR_CORRECTION) {
            throw new BusinessRuleViolationException(
                    "Journey legs cannot be edited while the claim is " + claim.getStatus());
        }
        return claim;
    }
}
