package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimActionHistoryEntry;
import in.gov.jci.hrms.dto.TravelClaimAboveCeilingExceedance;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ClaimSupplementaryBillRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TravelClaimActionRepository;
import in.gov.jci.hrms.repository.TravelClaimDocumentRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimOvernightStayRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * TA1 Employee Portal service for the TA/DA guided-submission claim (Step 1 - claim and journey
 * details). Modeled on {@code LtcApplicationService}'s draft/submit lifecycle.
 *
 * <p>"Prior approval document is mandatory before submission" (spec) is NOT enforced here yet -
 * the document-upload pipeline for this claim type is introduced in a later phase (TA3). Until
 * then, submit only validates the reference/date fields captured in this step; this is a known
 * gap, not an invented substitute.
 */
@Service
public class TravelClaimService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter REF_FMT = DateTimeFormatter.ofPattern("yyyy/MM");

    private final TravelClaimRepository claimRepository;
    private final TravelClaimActionRepository actionRepository;
    private final EmployeeRepository employeeRepository;
    private final TravelClaimJourneyLegRepository legRepository;
    private final TravelClaimOvernightStayRepository stayRepository;
    private final TravelClaimDocumentRepository documentRepository;
    private final TravelClaimAboveCeilingService aboveCeilingService;
    private final ClaimSupplementaryBillRepository supplementaryBillRepository;

    private Clock clock = Clock.system(IST);

    public TravelClaimService(
            TravelClaimRepository claimRepository,
            TravelClaimActionRepository actionRepository,
            EmployeeRepository employeeRepository,
            TravelClaimJourneyLegRepository legRepository,
            TravelClaimOvernightStayRepository stayRepository,
            TravelClaimDocumentRepository documentRepository,
            TravelClaimAboveCeilingService aboveCeilingService,
            ClaimSupplementaryBillRepository supplementaryBillRepository) {
        this.claimRepository = claimRepository;
        this.actionRepository = actionRepository;
        this.employeeRepository = employeeRepository;
        this.legRepository = legRepository;
        this.stayRepository = stayRepository;
        this.documentRepository = documentRepository;
        this.aboveCeilingService = aboveCeilingService;
        this.supplementaryBillRepository = supplementaryBillRepository;
    }

    public void setClock(Clock clock) { this.clock = clock; }

    // ---- Read ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public TravelClaimResponse getClaim(Long claimId) {
        return toResponse(requireClaim(claimId));
    }

    @Transactional(readOnly = true)
    public List<TravelClaimResponse> getMyClaims(String employeeCode) {
        Employee emp = requireEmployeeByCode(employeeCode);
        return claimRepository.findByEmployeeIdOrderByCreatedAtDesc(emp.getId())
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<TravelClaimActionHistoryEntry> getHistory(Long claimId) {
        requireClaim(claimId);
        var actions = actionRepository.findByClaim_IdOrderByActedAtAsc(claimId);
        var actorIds = actions.stream().map(TravelClaimAction::getActorEmployeeId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        var actors = employeeRepository.findAllById(actorIds).stream()
                .collect(java.util.stream.Collectors.toMap(Employee::getId, java.util.function.Function.identity()));
        return actions.stream().map(a -> {
            Employee actor = actors.get(a.getActorEmployeeId());
            return new TravelClaimActionHistoryEntry(
                    a.getId(), a.getActionType().name(), a.getActorEmployeeId(), a.getActorEmployeeCode(),
                    a.getFromStatus() != null ? a.getFromStatus().name() : null,
                    a.getToStatus() != null ? a.getToStatus().name() : null,
                    a.getActionReason(), a.getSupplementaryData(), a.getActedAt(),
                    actor != null ? actor.getFullName() : null,
                    actor != null && actor.getDesignation() != null ? actor.getDesignation().getTitle() : null);
        }).toList();
    }

    // ---- Create draft ---------------------------------------------------------

    @Transactional
    public TravelClaimResponse createDraft(TravelClaimRequest req, String actorEmployeeCode) {
        Employee applicant = requireEmployeeByCode(actorEmployeeCode);

        TravelClaim claim = new TravelClaim();
        claim.setEmployee(applicant);
        claim.setEmployeeCode(applicant.getEmployeeCode());
        applyDraftFields(claim, req);
        // claim starts transient with version pre-set to 0 (not null), so Spring Data's isNew()
        // check (keyed off the @Version field) misreads it as "not new" and save() would merge()
        // rather than persist() - capture the returned, genuinely-managed instance rather than
        // continuing to use the original transient reference below.
        claim = claimRepository.save(claim);
        recordAction(claim, TravelClaimActionType.CREATE, applicant.getId(), applicant.getEmployeeCode(),
                null, TravelClaimStatus.DRAFT, null, null);
        return toResponse(claim);
    }

    // ---- Update draft -----------------------------------------------------------

    @Transactional
    public TravelClaimResponse updateDraft(Long claimId, TravelClaimRequest req, String actorEmployeeCode) {
        TravelClaim claim = requireOwnedClaimForUpdate(claimId, actorEmployeeCode);
        requireEditable(claim);
        applyDraftFields(claim, req);
        validateNoOvernightStaysForLocalTour(claim);
        claimRepository.save(claim);
        recordAction(claim, TravelClaimActionType.UPDATE, claim.getEmployee().getId(), claim.getEmployeeCode(),
                claim.getStatus(), claim.getStatus(), null, null);
        return toResponse(claim);
    }

    // ---- Submit -----------------------------------------------------------------

    @Transactional
    public TravelClaimResponse submit(Long claimId, String actorEmployeeCode, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessRuleViolationException("idempotencyKey is required for submit");
        }

        var existing = claimRepository.findBySubmitIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            if (!existing.get().getId().equals(claimId) || !existing.get().getEmployeeCode().equals(actorEmployeeCode)) {
                throw new BusinessRuleViolationException("Idempotency key belongs to a different claim");
            }
            return toResponse(existing.get());
        }

        TravelClaim claim = requireOwnedClaimForUpdate(claimId, actorEmployeeCode);
        if (claim.getStatus() != TravelClaimStatus.DRAFT && claim.getStatus() != TravelClaimStatus.RETURNED_FOR_CORRECTION) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " cannot be submitted from status " + claim.getStatus());
        }

        validateForSubmit(claim);
        aboveCeilingService.requireCurrentAccommodationCalculation(claimId);
        aboveCeilingService.requireCurrentRoadCalculation(claimId);
        TravelClaimStatus prev = claim.getStatus();

        if (claim.getClaimRef() == null) {
            long seq = claimRepository.nextClaimRefSeq();
            claim.setClaimRef("TADA-CLAIM/" + ZonedDateTime.now(clock).format(REF_FMT) + "/" + String.format("%06d", seq));
        }
        claim.setStatus(TravelClaimStatus.SUBMITTED);
        claim.setSubmittedAt(Instant.now(clock));
        claim.setSubmitIdempotencyKey(idempotencyKey);

        claimRepository.save(claim);
        recordAction(claim, TravelClaimActionType.SUBMIT, claim.getEmployee().getId(), claim.getEmployeeCode(),
                prev, TravelClaimStatus.SUBMITTED, null, null);
        return toResponse(claim);
    }

    // ---- Cancel -----------------------------------------------------------------

    @Transactional
    public TravelClaimResponse cancel(Long claimId, String actorEmployeeCode, String reason) {
        TravelClaim claim = requireOwnedClaimForUpdate(claimId, actorEmployeeCode);
        if (claim.getStatus() != TravelClaimStatus.DRAFT && claim.getStatus() != TravelClaimStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " cannot be cancelled from status " + claim.getStatus());
        }
        TravelClaimStatus prev = claim.getStatus();
        claim.setStatus(TravelClaimStatus.CANCELLED);
        claimRepository.save(claim);
        recordAction(claim, TravelClaimActionType.CANCEL, claim.getEmployee().getId(), claim.getEmployeeCode(),
                prev, TravelClaimStatus.CANCELLED, reason, null);
        return toResponse(claim);
    }

    // ---- Validation -----------------------------------------------------------------

    private void validateForSubmit(TravelClaim claim) {
        if (claim.getPriorApprovalReference() == null || claim.getPriorApprovalReference().isBlank()) {
            throw new BusinessRuleViolationException("priorApprovalReference is required before submission");
        }
        if (claim.getPriorApprovalDate() == null) {
            throw new BusinessRuleViolationException("priorApprovalDate is required before submission");
        }
        if (claim.getPurpose() == null || claim.getPurpose().isBlank()) {
            throw new BusinessRuleViolationException("purpose is required before submission");
        }
        if (claim.getTourStartDate() == null || claim.getTourEndDate() == null) {
            throw new BusinessRuleViolationException("tourStartDate and tourEndDate are required before submission");
        }
        if (claim.getTourEndDate().isBefore(claim.getTourStartDate())) {
            throw new BusinessRuleViolationException("tourEndDate cannot be before tourStartDate");
        }
        if (!"LOCAL_TOUR".equals(claim.getTourNature()) && !"OUTSTATION".equals(claim.getTourNature())) {
            throw new BusinessRuleViolationException("tourNature must be LOCAL_TOUR or OUTSTATION before submission");
        }
        if (claim.getTourRequestId() == null && "LOCAL_TOUR".equals(claim.getTourNature()) && !claim.getTourStartDate().equals(claim.getTourEndDate())) {
            throw new BusinessRuleViolationException("LOCAL_TOUR requires tourStartDate and tourEndDate to be the same date");
        }
        validateNoOvernightStaysForLocalTour(claim);
        if (claim.getFromStation() == null || claim.getToStation() == null) {
            throw new BusinessRuleViolationException(
                    "At least one Journey Event Log entry is required before submission");
        }
        validateMandatoryDocuments(claim);
        validateAboveCeilingDeclared(claim);
    }

    /**
     * TA3 mandatory-document gate: tour/prior approval evidence is always required (priorApprovalReference
     * is itself always required above); Air/Rail evidence is required for every Air/Rail leg, unconditionally;
     * Road evidence is required for every Road leg UNLESS it is office-arranged or a self-vehicle mileage
     * claim; accommodation-bill evidence is required for every reimbursable overnight stay (OFFICIAL_ACCOMMODATION
     * is treated as non-reimbursable - no bill exists for government-provided quarters).
     */
    private void validateMandatoryDocuments(TravelClaim claim) {
        Long claimId = claim.getId();
        List<String> missing = new ArrayList<>();

        if (claim.getTourRequestId() == null && !documentRepository.existsByClaim_IdAndCategory(claimId, "TOUR_PRIOR_APPROVAL")) {
            missing.add("tour/prior approval evidence (reference " + claim.getPriorApprovalReference() + ")");
        }

        for (TravelClaimJourneyLeg leg : legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId)) {
            // Office-arranged transport is not an employee reimbursement and therefore does not
            // require employee ticket evidence at submission.
            if (leg.isOfficeArranged() || "OFFICE_ARRANGED".equals(leg.getJourneyMode())) {
                continue;
            }
            switch (leg.getJourneyMode()) {
                case "AIR" -> {
                    if (!documentRepository.existsByClaim_IdAndCategoryAndLeg_Id(claimId, "AIR_TICKET", leg.getId())) {
                        missing.add("Air ticket/boarding pass for leg " + leg.getSequenceNo()
                                + " (" + leg.getDepartureStation() + " -> " + leg.getArrivalStation() + ")");
                    }
                }
                case "RAIL" -> {
                    if (!documentRepository.existsByClaim_IdAndCategoryAndLeg_Id(claimId, "RAIL_TICKET", leg.getId())) {
                        missing.add("Rail ticket for leg " + leg.getSequenceNo()
                                + " (" + leg.getDepartureStation() + " -> " + leg.getArrivalStation() + ")");
                    }
                }
                case "ROAD" -> {
                    boolean exempt = leg.isOfficeArranged() || leg.isSelfVehicleMileageClaim()
                            || (TravelRoadSettlement.isTaxiOrAuto(leg) && !leg.isActualFareClaim());
                    if (!exempt && !documentRepository.existsByClaim_IdAndCategoryAndLeg_Id(claimId, "ROAD_TICKET", leg.getId())) {
                        missing.add("Road ticket/receipt for leg " + leg.getSequenceNo()
                                + " (" + leg.getDepartureStation() + " -> " + leg.getArrivalStation() + ")");
                    }
                }
                default -> { /* WATER, OFFICE_ARRANGED: no document category defined for these modes */ }
            }
        }

        for (TravelClaimOvernightStay stay : stayRepository.findByClaim_IdOrderBySequenceNoAsc(claimId)) {
            if (stay.isOfficeProvided()) {
                continue;
            }
            if (stay.getClaimedAmount() == null) missing.add("Claimed accommodation amount for overnight stay " + stay.getSequenceNo());
            if (!documentRepository.existsByClaim_IdAndCategoryAndStay_Id(claimId, "ACCOMMODATION_BILL", stay.getId())) {
                missing.add("Accommodation bill for overnight stay " + stay.getSequenceNo()
                        + " (" + stay.getCityOrLocation() + " on " + stay.getStayDate() + ")");
            }
        }

        if (!missing.isEmpty()) {
            throw new BusinessRuleViolationException("Missing mandatory TA/DA document evidence: " + String.join("; ", missing));
        }
    }

    /** A Local Tour is a same-day visit; an already-recorded stay also blocks changing a draft to Local Tour. */
    private void validateNoOvernightStaysForLocalTour(TravelClaim claim) {
        if ("LOCAL_TOUR".equals(claim.getTourNature())
                && !stayRepository.findByClaim_IdOrderBySequenceNoAsc(claim.getId()).isEmpty()) {
            throw new BusinessRuleViolationException(
                    "LOCAL_TOUR cannot include an overnight stay; remove the stay or select OUTSTATION");
        }
    }

    /** TA3 above-ceiling gate: every currently-detected exceedance must already be declared. */
    private void validateAboveCeilingDeclared(TravelClaim claim) {
        List<TravelClaimAboveCeilingExceedance> undeclared = aboveCeilingService.undeclaredExceedances(claim.getId());
        if (!undeclared.isEmpty()) {
            List<String> descriptions = undeclared.stream().map(e -> e.componentType()
                    + (e.legSequenceNo() != null ? " leg " + e.legSequenceNo() : "")
                    + (e.staySequenceNo() != null ? " overnight stay " + e.staySequenceNo() : "")
                    + (e.tourDate() != null ? " " + e.tourDate() : "")
                    + ": claimed " + e.claimedAmount() + " exceeds ceiling " + e.ceilingAmount()).toList();
            throw new BusinessRuleViolationException(
                    "Above-ceiling amounts must be declared before submission: " + String.join("; ", descriptions));
        }
    }

    // ---- Helpers ----------------------------------------------------------------

    TravelClaim requireClaim(Long id) {
        return claimRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + id));
    }

    TravelClaim requireOwnedClaimForUpdate(Long id, String employeeCode) {
        TravelClaim claim = claimRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + id));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException(
                    "Claim " + id + " does not belong to employee " + employeeCode);
        }
        return claim;
    }

    void requireEditable(TravelClaim claim) {
        if (claim.getStatus() != TravelClaimStatus.DRAFT && claim.getStatus() != TravelClaimStatus.RETURNED_FOR_CORRECTION) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " cannot be edited in status " + claim.getStatus());
        }
    }

    private Employee requireEmployeeByCode(String code) {
        return employeeRepository.findByEmployeeCode(code)
                .orElseThrow(() -> new BusinessRuleViolationException("Employee not found: employee code " + code));
    }

    private void applyDraftFields(TravelClaim claim, TravelClaimRequest req) {
        if (claim.getTourRequestId() != null) {
            // Preserve the sanctioned period/purpose/reference. Actual journey facts remain in journey legs.
            if ((req.priorApprovalReference() != null && !req.priorApprovalReference().equals(claim.getPriorApprovalReference()))
                || (req.priorApprovalDate() != null && !req.priorApprovalDate().equals(claim.getPriorApprovalDate()))
                || (req.approvalParticulars() != null && !req.approvalParticulars().equals(claim.getApprovalParticulars()))
                || (req.purpose() != null && !req.purpose().equals(claim.getPurpose()))
                || (req.tourStartDate() != null && !req.tourStartDate().equals(claim.getTourStartDate()))
                || (req.tourEndDate() != null && !req.tourEndDate().equals(claim.getTourEndDate()))
                || (req.tourNature() != null && !req.tourNature().equals(claim.getTourNature()))) {
                throw new BusinessRuleViolationException("This claim is linked to an approved tour. Sanction details cannot be changed in the claim.");
            }
        }
        if (req.priorApprovalReference() != null) claim.setPriorApprovalReference(req.priorApprovalReference());
        if (req.priorApprovalDate() != null) claim.setPriorApprovalDate(req.priorApprovalDate());
        if (req.purpose() != null) claim.setPurpose(req.purpose());
        if (req.approvalParticulars() != null) claim.setApprovalParticulars(req.approvalParticulars());
        if (req.tourStartDate() != null) claim.setTourStartDate(req.tourStartDate());
        if (req.tourEndDate() != null) claim.setTourEndDate(req.tourEndDate());
        if (req.advanceReceived() != null) claim.setAdvanceReceived(req.advanceReceived());
        if (req.claimRemarks() != null) claim.setClaimRemarks(req.claimRemarks());
        if (req.tourNature() != null) {
            if (!"LOCAL_TOUR".equals(req.tourNature()) && !"OUTSTATION".equals(req.tourNature())) {
                throw new BusinessRuleViolationException("tourNature must be LOCAL_TOUR or OUTSTATION");
            }
            claim.setTourNature(req.tourNature());
        }
    }

    void recordAction(TravelClaim claim, TravelClaimActionType actionType,
                       Long actorEmployeeId, String actorEmployeeCode,
                       TravelClaimStatus from, TravelClaimStatus to,
                       String reason, String supplementaryData) {
        TravelClaimAction action = new TravelClaimAction();
        action.setClaim(claim);
        action.setActionType(actionType);
        action.setActorEmployeeId(actorEmployeeId);
        action.setActorEmployeeCode(actorEmployeeCode);
        action.setFromStatus(from);
        action.setToStatus(to);
        action.setActionReason(reason);
        action.setSupplementaryData(supplementaryData);
        actionRepository.save(action);
    }

    TravelClaimResponse toResponse(TravelClaim claim) {
        return new TravelClaimResponse(
                claim.getId(), claim.getClaimRef(),
                claim.getEmployee().getId(), claim.getEmployeeCode(), claim.getStatus().name(),
                claim.getPriorApprovalReference(), claim.getPriorApprovalDate(),
                claim.getPurpose(), claim.getApprovalParticulars(),
                claim.getTourStartDate(), claim.getTourEndDate(), claim.getTourNature(),
                claim.getTravelMode(), claim.getFromStation(), claim.getToStation(),
                claim.getAdvanceReceived(), claim.getClaimRemarks(),
                claim.getCreatedAt(), claim.getSubmittedAt(), claim.getVersion(),
                claim.getPhysicalBillStatus().name(), claim.getPhysicalBillStatusAt(),
                financeStageLabel(claim), claim.getTourRequestId());
    }

    /**
     * TA5: read-only composite Finance stage for the employee portal - never reveals internal
     * Finance notes/reasons, maker/checker identities, or payment reference/bank details, only
     * which of the six published stages the claim is currently in.
     */
    private String financeStageLabel(TravelClaim claim) {
        if (claim.getStatus() == TravelClaimStatus.FINANCIALLY_APPROVED) {
            return supplementaryBillRepository.findByIdempotencyKey(
                            ClaimSupplementaryBill.TADA_REIMBURSEMENT + ":" + claim.getId())
                    .map(bill -> bill.getStatus() == ClaimSupplementaryBill.Status.PAID
                            || bill.getStatus() == ClaimSupplementaryBill.Status.REVERSED
                            ? "PAYMENT_RECORDED" : "PAYMENT_PREPARED")
                    .orElse("FINANCE_APPROVED");
        }
        if (claim.getStatus() != TravelClaimStatus.HR_APPROVED) {
            return null;
        }
        return switch (claim.getFinanceBillStatus()) {
            case PENDING_EXAMINATION -> "FORWARDED_TO_FINANCE";
            case UNDER_EXAMINATION -> "UNDER_FINANCE_EXAMINATION";
            case RETURNED_TO_HR -> "RETURNED_TO_HR";
            case APPROVED -> "FINANCE_APPROVED";
        };
    }
}
