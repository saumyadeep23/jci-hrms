package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TravelClaimAboveCeilingDeclarationRequest;
import in.gov.jci.hrms.dto.TravelClaimAboveCeilingDeclarationResponse;
import in.gov.jci.hrms.dto.TravelClaimAboveCeilingExceedance;
import in.gov.jci.hrms.dto.TravelClaimAccommodationDayCalculation;
import in.gov.jci.hrms.dto.TravelClaimDayWiseDaCalculation;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegCalculation;
import in.gov.jci.hrms.dto.TravelClaimRoadLegCalculation;
import in.gov.jci.hrms.dto.TravelClaimRoadLocalTourDetail;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAboveCeilingDeclaration;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.entity.TravelClaimDaClaimLine;
import in.gov.jci.hrms.entity.TravelClaimDocument;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.TravelClaimAboveCeilingDeclarationRepository;
import in.gov.jci.hrms.repository.TravelClaimActionRepository;
import in.gov.jci.hrms.repository.TravelClaimCalculationSnapshotRepository;
import in.gov.jci.hrms.repository.TravelClaimDaClaimLineRepository;
import in.gov.jci.hrms.repository.TravelClaimDocumentRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimOvernightStayRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * TA3: detects "claimed amount exceeds the TA2-resolved ceiling" against a claim's LATEST
 * calculation snapshot only, and persists an employee declaration (reason + supporting document)
 * for each one. Never recomputes or re-derives TA2 eligibility/ceilings itself - it only reads the
 * snapshot's already-persisted detail JSON and TA1's already-persisted claimed figures
 * (journey/road leg {@code fareAmount}, overnight stay {@code claimedAmount}, DA claim line
 * {@code claimedAmount}). An item in {@code POLICY_CONFIGURATION_GAP}/{@code UNRESOLVED}/
 * {@code NON_ADMISSIBLE}/{@code NOT_CONFIGURED} state is never treated as an exceedance or an
 * approval route - only a {@code RESOLVED} item with a real ceiling/eligible figure can exceed it.
 */
@Service
public class TravelClaimAboveCeilingService {

    private final TravelClaimRepository claimRepository;
    private final TravelClaimJourneyLegRepository legRepository;
    private final TravelClaimOvernightStayRepository stayRepository;
    private final TravelClaimDaClaimLineRepository daClaimLineRepository;
    private final TravelClaimCalculationSnapshotRepository snapshotRepository;
    private final TravelClaimDocumentRepository documentRepository;
    private final TravelClaimAboveCeilingDeclarationRepository declarationRepository;
    private final TravelClaimActionRepository actionRepository;
    private final ObjectMapper objectMapper;

    public TravelClaimAboveCeilingService(
            TravelClaimRepository claimRepository,
            TravelClaimJourneyLegRepository legRepository,
            TravelClaimOvernightStayRepository stayRepository,
            TravelClaimDaClaimLineRepository daClaimLineRepository,
            TravelClaimCalculationSnapshotRepository snapshotRepository,
            TravelClaimDocumentRepository documentRepository,
            TravelClaimAboveCeilingDeclarationRepository declarationRepository,
            TravelClaimActionRepository actionRepository,
            ObjectMapper objectMapper) {
        this.claimRepository = claimRepository;
        this.legRepository = legRepository;
        this.stayRepository = stayRepository;
        this.daClaimLineRepository = daClaimLineRepository;
        this.snapshotRepository = snapshotRepository;
        this.documentRepository = documentRepository;
        this.declarationRepository = declarationRepository;
        this.actionRepository = actionRepository;
        this.objectMapper = objectMapper;
    }

    /** Current exceedances against the claim's latest snapshot; empty if no snapshot exists yet. */
    @Transactional(readOnly = true)
    public List<TravelClaimAboveCeilingExceedance> evaluate(Long claimId) {
        Optional<TravelClaimCalculationSnapshot> latest = snapshotRepository
                .findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst();
        if (latest.isEmpty()) {
            return List.of();
        }
        return evaluateAgainst(claimId, latest.get());
    }

    private List<TravelClaimAboveCeilingExceedance> evaluateAgainst(Long claimId, TravelClaimCalculationSnapshot snapshot) {
        List<TravelClaimAboveCeilingExceedance> exceedances = new ArrayList<>();
        List<TravelClaimJourneyLeg> legs = legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        Map<Long, TravelClaimJourneyLeg> legsById = legs.stream()
                .collect(java.util.stream.Collectors.toMap(TravelClaimJourneyLeg::getId, l -> l));

        List<TravelClaimJourneyLegCalculation> journey = fromJson(snapshot.getJourneyEligibilityDetail(),
                new TypeReference<List<TravelClaimJourneyLegCalculation>>() {});
        for (TravelClaimJourneyLegCalculation item : journey == null ? List.<TravelClaimJourneyLegCalculation>of() : journey) {
            if (!"RESOLVED".equals(item.state()) || item.eligibleAmount() == null) continue;
            TravelClaimJourneyLeg leg = legsById.get(item.legId());
            if (leg == null || leg.getFareAmount() == null) continue;
            if (leg.getFareAmount().compareTo(item.eligibleAmount()) > 0) {
                exceedances.add(exceedanceFor(snapshot, "JOURNEY_LEG", leg, null, null, null,
                        leg.getFareAmount(), item.eligibleAmount()));
            }
        }

        TravelClaimRoadLocalTourDetail roadLocalTour = fromJson(snapshot.getRoadLocalTourDetail(),
                new TypeReference<TravelClaimRoadLocalTourDetail>() {});
        List<TravelClaimRoadLegCalculation> road = roadLocalTour == null ? List.of() : roadLocalTour.road();
        for (TravelClaimRoadLegCalculation item : road) {
            if (!"RESOLVED".equals(item.state()) || item.eligibleAmount() == null) continue;
            TravelClaimJourneyLeg leg = legsById.get(item.legId());
            if (leg == null || leg.getFareAmount() == null || (TravelRoadSettlement.isTaxiOrAuto(leg) && !leg.isActualFareClaim())) continue;
            if (leg.getFareAmount().compareTo(item.eligibleAmount()) > 0) {
                exceedances.add(exceedanceFor(snapshot, "ROAD_LEG", leg, null, null, null,
                        leg.getFareAmount(), item.eligibleAmount()));
            }
        }

        List<TravelClaimOvernightStay> stays = stayRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        List<TravelClaimAccommodationDayCalculation> accommodation = fromJson(snapshot.getAccommodationDetail(),
                new TypeReference<List<TravelClaimAccommodationDayCalculation>>() {});
        for (TravelClaimOvernightStay stay : stays) {
            if (stay.isOfficeProvided() || stay.getClaimedAmount() == null || stay.getNumberOfNights() == null) continue;
            LocalDate from = stay.getStayDate();
            LocalDate to = stay.getStayDate().plusDays(Math.max(0, stay.getNumberOfNights() - 1));
            BigDecimal ceilingTotal = null;
            for (TravelClaimAccommodationDayCalculation day : accommodation == null ? List.<TravelClaimAccommodationDayCalculation>of() : accommodation) {
                if (!"RESOLVED".equals(day.state()) || day.ceilingAmount() == null || (day.stayId() != null && !day.stayId().equals(stay.getId()))) continue;
                if (!day.date().isBefore(from) && !day.date().isAfter(to)) {
                    ceilingTotal = ceilingTotal == null ? day.ceilingAmount() : ceilingTotal.add(day.ceilingAmount());
                }
            }
            if (ceilingTotal != null && stay.getClaimedAmount().compareTo(ceilingTotal) > 0) {
                exceedances.add(exceedanceFor(snapshot, "ACCOMMODATION_STAY", null, stay, null, null,
                        stay.getClaimedAmount(), ceilingTotal));
            }
        }

        List<TravelClaimDaClaimLine> daLines = daClaimLineRepository.findByClaim_IdOrderByTourDateAsc(claimId);
        List<TravelClaimDayWiseDaCalculation> dayWiseDa = fromJson(snapshot.getDayWiseDaDetail(),
                new TypeReference<List<TravelClaimDayWiseDaCalculation>>() {});
        Map<LocalDate, TravelClaimDayWiseDaCalculation> daByDate = (dayWiseDa == null ? List.<TravelClaimDayWiseDaCalculation>of() : dayWiseDa)
                .stream().collect(java.util.stream.Collectors.toMap(TravelClaimDayWiseDaCalculation::date, d -> d, (a, b) -> a));
        for (TravelClaimDaClaimLine line : daLines) {
            TravelClaimDayWiseDaCalculation day = daByDate.get(line.getTourDate());
            if (day == null || !"RESOLVED".equals(day.state())) continue;
            BigDecimal ceiling = day.ceilingAmount() != null ? day.ceilingAmount() : day.eligibleAmount();
            if (ceiling == null) continue;
            if (line.getClaimedAmount().compareTo(ceiling) > 0) {
                exceedances.add(exceedanceFor(snapshot, "DA_DATE", null, null, line, line.getTourDate(),
                        line.getClaimedAmount(), ceiling));
            }
        }

        return exceedances;
    }

    private TravelClaimAboveCeilingExceedance exceedanceFor(
            TravelClaimCalculationSnapshot snapshot, String componentType,
            TravelClaimJourneyLeg leg, TravelClaimOvernightStay stay, TravelClaimDaClaimLine daLine, LocalDate tourDate,
            BigDecimal claimedAmount, BigDecimal ceilingAmount) {
        Long legId = leg != null ? leg.getId() : null;
        Integer legSeq = leg != null ? leg.getSequenceNo() : null;
        Long stayId = stay != null ? stay.getId() : null;
        Integer staySeq = stay != null ? stay.getSequenceNo() : null;
        Long daLineId = daLine != null ? daLine.getId() : null;
        boolean declared = findExistingDeclaration(snapshot.getClaim().getId(), snapshot.getId(), componentType, legId, stayId, daLineId)
                .map(d -> d.getClaimedAmount().compareTo(claimedAmount) == 0 && d.getCeilingAmount().compareTo(ceilingAmount) == 0)
                .orElse(false);
        return new TravelClaimAboveCeilingExceedance(
                snapshot.getId(), snapshot.getSnapshotVersion(), componentType, legId, legSeq, stayId, staySeq,
                daLineId, tourDate, claimedAmount, ceilingAmount, declared);
    }

    private Optional<TravelClaimAboveCeilingDeclaration> findExistingDeclaration(
            Long claimId, Long snapshotId, String componentType, Long legId, Long stayId, Long daLineId) {
        if (legId != null) {
            return declarationRepository.findByClaim_IdAndCalculationSnapshot_IdAndComponentTypeAndLeg_Id(claimId, snapshotId, componentType, legId);
        }
        if (stayId != null) {
            return declarationRepository.findByClaim_IdAndCalculationSnapshot_IdAndComponentTypeAndStay_Id(claimId, snapshotId, componentType, stayId);
        }
        if (daLineId != null) {
            return declarationRepository.findByClaim_IdAndCalculationSnapshot_IdAndComponentTypeAndDaClaimLine_Id(claimId, snapshotId, componentType, daLineId);
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public List<TravelClaimAboveCeilingDeclarationResponse> listDeclarations(Long claimId, String employeeCode) {
        requireOwnedClaim(claimId, employeeCode);
        return declarationRepository.findByClaim_IdOrderByDeclaredAtAsc(claimId)
                .stream().map(TravelClaimAboveCeilingDeclarationResponse::from).toList();
    }

    @Transactional
    public TravelClaimAboveCeilingDeclarationResponse declare(
            Long claimId, String employeeCode, TravelClaimAboveCeilingDeclarationRequest req) {
        TravelClaim claim = requireOwnedClaim(claimId, employeeCode);
        if (req.reason() == null || req.reason().isBlank()) {
            throw new BusinessRuleViolationException("reason is required for an above-ceiling declaration");
        }
        if (req.supportingDocumentId() == null) {
            throw new BusinessRuleViolationException("supportingDocumentId is required for an above-ceiling declaration");
        }
        TravelClaimDocument supportingDocument = documentRepository.findByIdAndClaim_Id(req.supportingDocumentId(), claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + req.supportingDocumentId() + " not found on claim " + claimId));
        if (!"ABOVE_CEILING_JUSTIFICATION".equals(supportingDocument.getCategory())) {
            throw new BusinessRuleViolationException("supportingDocumentId must be an ABOVE_CEILING_JUSTIFICATION document");
        }

        Optional<TravelClaimCalculationSnapshot> latest = snapshotRepository
                .findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst();
        TravelClaimCalculationSnapshot snapshot = latest.orElseThrow(() -> new BusinessRuleViolationException(
                "A policy calculation must be run before declaring an above-ceiling amount"));

        List<TravelClaimAboveCeilingExceedance> current = evaluateAgainst(claimId, snapshot);
        TravelClaimAboveCeilingExceedance match = current.stream()
                .filter(e -> e.componentType().equals(req.componentType())
                        && java.util.Objects.equals(e.legId(), req.legId())
                        && java.util.Objects.equals(e.stayId(), req.stayId())
                        && java.util.Objects.equals(e.tourDate(), req.tourDate()))
                .findFirst()
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No current above-ceiling exceedance matches this declaration request"));
        if (match.declared()) {
            throw new BusinessRuleViolationException("This exceedance is already declared for the current calculation");
        }

        TravelClaimAboveCeilingDeclaration declaration = new TravelClaimAboveCeilingDeclaration();
        declaration.setClaim(claim);
        declaration.setCalculationSnapshot(snapshot);
        declaration.setComponentType(match.componentType());
        if (match.legId() != null) {
            declaration.setLeg(legRepository.findByIdAndClaim_Id(match.legId(), claimId).orElseThrow());
        }
        if (match.stayId() != null) {
            declaration.setStay(stayRepository.findByIdAndClaim_Id(match.stayId(), claimId).orElseThrow());
        }
        if (match.daClaimLineId() != null) {
            declaration.setDaClaimLine(daClaimLineRepository.findByIdAndClaim_Id(match.daClaimLineId(), claimId).orElseThrow());
        }
        declaration.setTourDate(match.tourDate());
        declaration.setClaimedAmount(match.claimedAmount());
        declaration.setCeilingAmount(match.ceilingAmount());
        declaration.setReason(req.reason());
        declaration.setSupportingDocument(supportingDocument);
        declaration.setDeclaredBy(claim.getEmployee());
        declaration = declarationRepository.save(declaration);

        recordAction(claim, TravelClaimActionType.ABOVE_CEILING_DECLARE,
                "Declared above-ceiling " + match.componentType() + ": claimed " + match.claimedAmount()
                        + " exceeds ceiling " + match.ceilingAmount());
        return TravelClaimAboveCeilingDeclarationResponse.from(declaration);
    }

    @Transactional(readOnly = true)
    public void requireCurrentRoadCalculation(Long claimId) {
        var legs = legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        if (legs.stream().noneMatch(TravelRoadSettlement::isTaxiOrAuto)) return;
        var snapshot = snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst()
                .orElseThrow(() -> new BusinessRuleViolationException("Recalculate road reimbursement before submission"));
        var context = fromJson(snapshot.getEmployeeContextSnapshot(), new TypeReference<java.util.Map<String, Object>>() {});
        String current = TravelRoadSettlement.fingerprint(legs,
                leg -> documentRepository.existsByClaim_IdAndCategoryAndLeg_Id(claimId, "ROAD_TICKET", leg.getId()));
        if (context == null || !current.equals(context.get("roadInputFingerprint"))) throw new BusinessRuleViolationException(
                "Road journey, fare request or bill evidence changed. Recalculate before submission");
    }

    @Transactional(readOnly = true)
    public void requireCurrentAccommodationCalculation(Long claimId) {
        var stays = stayRepository.findByClaim_IdOrderBySequenceNoAsc(claimId);
        var latest = snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst();
        if (latest.isEmpty() && stays.isEmpty()) return;
        var snapshot = latest.orElseThrow(() -> new BusinessRuleViolationException("Recalculate the claim after recording accommodation before submission"));
        var context = fromJson(snapshot.getEmployeeContextSnapshot(), new TypeReference<java.util.Map<String, Object>>() {});
        String current = TravelAccommodationCalculator.fingerprint(stays,
                stay -> documentRepository.existsByClaim_IdAndCategoryAndStay_Id(claimId, "ACCOMMODATION_BILL", stay.getId()));
        if (context == null || !current.equals(context.get("accommodationInputFingerprint"))) {
            throw new BusinessRuleViolationException("Accommodation or bill evidence changed, or the calculation predates night-based reimbursement. Recalculate before submission");
        }
    }

    /** Used by {@code TravelClaimService} at submission time: any current exceedance not yet declared. */
    @Transactional(readOnly = true)
    public List<TravelClaimAboveCeilingExceedance> undeclaredExceedances(Long claimId) {
        return evaluate(claimId).stream().filter(e -> !e.declared()).toList();
    }

    private <T> T fromJson(String json, TypeReference<T> type) {
        if (json == null) return null;
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            return null;
        }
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

    private TravelClaim requireOwnedClaim(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findById(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException("Claim " + claimId + " does not belong to employee " + employeeCode);
        }
        return claim;
    }
}
