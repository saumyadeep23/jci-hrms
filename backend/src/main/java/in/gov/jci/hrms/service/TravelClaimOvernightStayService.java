package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimOvernightStayRequest;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayResponse;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import in.gov.jci.hrms.entity.TravelClaimTourLocation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.TravelClaimActionRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimOvernightStayRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import in.gov.jci.hrms.repository.TravelClaimTourLocationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Manages the Overnight Stay Intimation register (Step 1B) - a repeatable 1:N stay register on a
 * {@link TravelClaim}, required for every overnight stay during the approved tour period.
 *
 * <p>Full accommodation-reimbursement admissibility (tour period + journey-timeline linkage +
 * intimation + uploaded bill, per the spec) is assessed once the eligibility engine (TA2) and
 * document pipeline (TA3) exist. This service enforces the structural checks available today:
 * the claim must have at least one Journey Event Log entry before a stay can be recorded (the
 * "linked to the journey timeline" requirement), the stay must fall within the claim's approved
 * tour period unless an authorised exception is recorded, and numberOfNights must be consistent
 * with the recorded check-in/check-out.
 */
@Service
public class TravelClaimOvernightStayService {

    private final TravelClaimRepository claimRepository;
    private final TravelClaimOvernightStayRepository stayRepository;
    private final TravelClaimJourneyLegRepository legRepository;
    private final TravelClaimActionRepository actionRepository;
    private final TravelClaimTourLocationRepository locationRepository;

    public TravelClaimOvernightStayService(
            TravelClaimRepository claimRepository,
            TravelClaimOvernightStayRepository stayRepository,
            TravelClaimJourneyLegRepository legRepository,
            TravelClaimActionRepository actionRepository,
            TravelClaimTourLocationRepository locationRepository) {
        this.claimRepository = claimRepository;
        this.stayRepository = stayRepository;
        this.legRepository = legRepository;
        this.actionRepository = actionRepository;
        this.locationRepository = locationRepository;
    }

    @Transactional(readOnly = true)
    public List<TravelClaimOvernightStayResponse> listStays(Long claimId) {
        return stayRepository.findByClaim_IdOrderBySequenceNoAsc(claimId)
                .stream().map(TravelClaimOvernightStayResponse::from).toList();
    }

    @Transactional
    public List<TravelClaimOvernightStayResponse> addStay(
            Long claimId, String employeeCode, TravelClaimOvernightStayRequest req) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        validateStayFields(req);
        requireAtLeastOneJourneyLeg(claimId);
        validateTourPeriod(claim, req.stayDate(),
                Boolean.TRUE.equals(req.outOfTourException()), req.outOfTourExceptionReason());
        validateTourPeriod(claim, req.checkOutDateTime().toLocalDate(), Boolean.TRUE.equals(req.outOfTourException()), req.outOfTourExceptionReason());
        rejectIfLocalTour(claim, req.stayDate());

        List<TravelClaimOvernightStay> existing = stayRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        int nextSeq = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getSequenceNo() + 1;

        TravelClaimOvernightStay stay = new TravelClaimOvernightStay();
        stay.setClaim(claim);
        stay.setSequenceNo(nextSeq);
        applyFields(stay, req);
        stayRepository.save(stay);
        recordAction(claim, TravelClaimActionType.OVERNIGHT_STAY_ADD,
                "Added overnight stay " + nextSeq + ": " + req.cityOrLocation() + " on " + req.stayDate());
        return listStays(claimId);
    }

    @Transactional
    public List<TravelClaimOvernightStayResponse> updateStay(
            Long claimId, Long stayId, String employeeCode, TravelClaimOvernightStayRequest req) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        TravelClaimOvernightStay stay = stayRepository.findByIdAndClaim_Id(stayId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Overnight stay " + stayId + " not found on claim " + claimId));
        validateStayFields(req);
        validateTourPeriod(claim, req.stayDate(),
                Boolean.TRUE.equals(req.outOfTourException()), req.outOfTourExceptionReason());
        validateTourPeriod(claim, req.checkOutDateTime().toLocalDate(), Boolean.TRUE.equals(req.outOfTourException()), req.outOfTourExceptionReason());
        rejectIfLocalTour(claim, req.stayDate());

        applyFields(stay, req);
        stay.setUpdatedAt(Instant.now());
        stayRepository.save(stay);
        recordAction(claim, TravelClaimActionType.OVERNIGHT_STAY_UPDATE, "Updated overnight stay " + stay.getSequenceNo());
        return listStays(claimId);
    }

    @Transactional
    public List<TravelClaimOvernightStayResponse> removeStay(Long claimId, Long stayId, String employeeCode) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        TravelClaimOvernightStay stay = stayRepository.findByIdAndClaim_Id(stayId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Overnight stay " + stayId + " not found on claim " + claimId));
        int removedSeq = stay.getSequenceNo();
        stayRepository.delete(stay);
        stayRepository.flush();
        recordAction(claim, TravelClaimActionType.OVERNIGHT_STAY_REMOVE, "Removed overnight stay " + removedSeq);
        return listStays(claimId);
    }

    // ---- Validation -----------------------------------------------------------

    private void validateStayFields(TravelClaimOvernightStayRequest req) {
        if (req.stayDate() == null) {
            throw new BusinessRuleViolationException("Overnight stay date is required");
        }
        if (req.cityOrLocation() == null || req.cityOrLocation().isBlank()) {
            throw new BusinessRuleViolationException("Overnight stay city/location is required");
        }
        if (req.checkInDateTime() == null || req.checkOutDateTime() == null) {
            throw new BusinessRuleViolationException("Overnight stay check-in and check-out are required");
        }
        if (!req.checkOutDateTime().isAfter(req.checkInDateTime())) {
            throw new BusinessRuleViolationException("Overnight stay check-out must be after check-in");
        }
        if (req.numberOfNights() == null || req.numberOfNights() < 1) {
            throw new BusinessRuleViolationException("Overnight stay numberOfNights must be at least 1");
        }
        long actualNights = java.time.temporal.ChronoUnit.DAYS.between(req.checkInDateTime().toLocalDate(), req.checkOutDateTime().toLocalDate());
        if (actualNights < 1 || req.numberOfNights() != actualNights || !req.stayDate().equals(req.checkInDateTime().toLocalDate())) {
            throw new BusinessRuleViolationException("Stay date must match check-in; numberOfNights must equal the calendar nights between check-in and check-out");
        }
        if (req.claimedAmount() != null && req.claimedAmount().signum() < 0) throw new BusinessRuleViolationException("Accommodation claimed amount cannot be negative");
        if ((Boolean.TRUE.equals(req.officeArranged()) || "OFFICIAL_ACCOMMODATION".equals(req.accommodationType()))
                && req.claimedAmount() != null && req.claimedAmount().signum() != 0) {
            throw new BusinessRuleViolationException("Office-arranged accommodation cannot include employee reimbursement");
        }
        if (req.accommodationType() == null || req.accommodationType().isBlank()) {
            throw new BusinessRuleViolationException("Overnight stay accommodationType is required");
        }
        Set<String> validTypes = Set.of("HOTEL", "GUEST_HOUSE", "OFFICIAL_ACCOMMODATION", "OTHER");
        if (!validTypes.contains(req.accommodationType())) {
            throw new BusinessRuleViolationException(
                    "accommodationType must be one of HOTEL, GUEST_HOUSE, OFFICIAL_ACCOMMODATION, OTHER");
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
        if (req.tourLocationId() == null) {
            throw new BusinessRuleViolationException("An overnight stay requires a linked Tour Location");
        }
    }

    private void requireAtLeastOneJourneyLeg(Long claimId) {
        if (legRepository.countByClaim_Id(claimId) == 0) {
            throw new BusinessRuleViolationException(
                    "At least one Journey Event Log entry is required before recording an overnight stay");
        }
    }

    /**
     * Context decision #3/#6: one tour nature per calendar day is enforced on the Journey Event Log
     * itself, which makes this check exact - a stay is rejected only if the day it falls on is
     * (unambiguously, via the leg(s) covering it) LOCAL_TOUR. A day with no covering leg at all, or
     * legs that don't carry a tourNature yet, is not rejected here (completeness is enforced later,
     * at TA2 calculation/submit time).
     */
    private void rejectIfLocalTour(TravelClaim claim, LocalDate stayDate) {
        if ("LOCAL_TOUR".equals(claim.getTourNature())) {
            throw new BusinessRuleViolationException(
                    "An overnight stay cannot be recorded against a Local Tour day (" + stayDate + ")");
        }
    }

    private void validateTourPeriod(TravelClaim claim, LocalDate stayDate,
                                     boolean exceptionClaimed, String exceptionReason) {
        if (claim.getTourStartDate() == null || claim.getTourEndDate() == null) {
            return;
        }
        boolean withinPeriod = !stayDate.isBefore(claim.getTourStartDate())
                && !stayDate.isAfter(claim.getTourEndDate());
        if (withinPeriod) {
            return;
        }
        if (exceptionClaimed && exceptionReason != null && !exceptionReason.isBlank()) {
            return;
        }
        throw new BusinessRuleViolationException(
                "Overnight stay date " + stayDate + " falls outside the approved tour period "
                        + claim.getTourStartDate() + " - " + claim.getTourEndDate()
                        + "; record an authorised exception to proceed");
    }

    // ---- Helpers ----------------------------------------------------------------

    private void applyFields(TravelClaimOvernightStay stay, TravelClaimOvernightStayRequest req) {
        stay.setStayDate(req.stayDate());
        stay.setCityOrLocation(req.cityOrLocation());
        stay.setHotelOrGuestHouseName(req.hotelOrGuestHouseName());
        stay.setCheckInDateTime(req.checkInDateTime());
        stay.setCheckOutDateTime(req.checkOutDateTime());
        stay.setNumberOfNights(req.numberOfNights());
        stay.setAccommodationType(req.accommodationType());
        stay.setIntimationReference(req.intimationReference());
        stay.setOutOfTourException(Boolean.TRUE.equals(req.outOfTourException()));
        stay.setOutOfTourExceptionReason(req.outOfTourExceptionReason());
        stay.setRemarks(req.remarks());
        // tourLocationCityCategory is never written for new edits - it is a legacy column retained
        // only for historical rows. The canonical city class comes solely from the linked Tour Location.
        stay.setTourLocation(resolveTourLocation(stay.getClaim().getId(), req.tourLocationId()));
        stay.setOfficeArranged(Boolean.TRUE.equals(req.officeArranged()));
        stay.setClaimedAmount(stay.isOfficeProvided() ? java.math.BigDecimal.ZERO : req.claimedAmount());
    }

    /** Resolves a tourLocationId strictly against the same claim and only if the location is active. */
    private TravelClaimTourLocation resolveTourLocation(Long claimId, Long tourLocationId) {
        return locationRepository.findByIdAndClaim_IdAndActiveTrue(tourLocationId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Tour location " + tourLocationId + " is not a valid active location on this claim"));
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

    private TravelClaim requireOwnedEditableClaim(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " does not belong to employee " + employeeCode);
        }
        if (claim.getStatus() != TravelClaimStatus.DRAFT && claim.getStatus() != TravelClaimStatus.RETURNED_FOR_CORRECTION) {
            throw new BusinessRuleViolationException(
                    "Overnight stays cannot be edited while the claim is " + claim.getStatus());
        }
        return claim;
    }
}
