package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TravelClaimFinanceDetailResponse;
import in.gov.jci.hrms.dto.TravelClaimFinancePaymentStatus;
import in.gov.jci.hrms.dto.TravelClaimFinanceWorkspaceItem;
import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.entity.TravelClaimFinanceBillStatus;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ClaimSupplementaryBillRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TravelClaimActionRepository;
import in.gov.jci.hrms.repository.TravelClaimCalculationSnapshotRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * TA5: Finance Bill Examination, Approval, and Payment Recording workspace. Finance may examine,
 * return, or approve only a claim HR has already cleared and forwarded (status HR_APPROVED -
 * which, by TA4's own invariant, implies the physical bill is RECEIVED and HR's document check is
 * complete). Finance never recalculates TA/DA entitlement or mutates submitted employee data: this
 * service only reads the TA1-TA4 claim/snapshot/documents and writes its own orthogonal
 * {@code finance_bill_status} block plus immutable {@link TravelClaimAction} history.
 *
 * <p>Approval is the only real {@link TravelClaimStatus} transition this service performs
 * (HR_APPROVED -&gt; FINANCIALLY_APPROVED) and, in the same action, idempotently hands the claim off
 * to the existing {@link ClaimSupplementaryBillService} (TADA_REIMBURSEMENT) for payment
 * preparation/approval/release/correction - this service never duplicates that payment machinery.
 *
 * <p>Maker/checker split, enforced by the controller's permission gates (not re-checked here):
 * FIN_MAKER_DISB (+ FIN_ADMIN_DISB/FIN_ADMIN, who include every maker permission) may view and
 * examine; only FIN_ADMIN_DISB/FIN_ADMIN may return to HR or approve. HR's own re-forward after
 * resolving a return reuses the existing TRAVEL_CLAIM_FORWARD_TO_FINANCE permission
 * (HR_ADMIN_BILL/HR_ADMIN) and is implemented here rather than in TA4's own service, so TA4's
 * tested forward-to-Finance guard never needs to be reopened.
 */
@Service
public class TravelClaimFinanceApprovalService {

    /** Only a claim HR has forwarded (and not yet Finance-approved) is Finance-actionable. */
    private static final Set<TravelClaimStatus> FINANCE_ACTIONABLE = Set.of(TravelClaimStatus.HR_APPROVED);

    /** Statuses visible in the workspace listing - includes FINANCIALLY_APPROVED so approved claims remain visible for audit. */
    private static final Set<TravelClaimStatus> WORKSPACE_VISIBLE =
            Set.of(TravelClaimStatus.HR_APPROVED, TravelClaimStatus.FINANCIALLY_APPROVED);

    private static final Set<TravelClaimActionType> FORWARD_ACTION_TYPES =
            Set.of(TravelClaimActionType.HR_APPROVE, TravelClaimActionType.HR_REFORWARD_TO_FINANCE);

    private final TravelClaimRepository claimRepository;
    private final TravelClaimActionRepository actionRepository;
    private final TravelClaimCalculationSnapshotRepository snapshotRepository;
    private final ClaimSupplementaryBillRepository supplementaryBillRepository;
    private final ClaimSupplementaryBillService supplementaryBillService;
    private final EmployeeRepository employeeRepository;
    private final ObjectMapper objectMapper;
    private final TravelClaimHrAssessmentService hrAssessments;
    private final in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository legRepository;
    private final in.gov.jci.hrms.repository.TravelClaimDocumentRepository documentRepository;

    public TravelClaimFinanceApprovalService(
            TravelClaimRepository claimRepository,
            TravelClaimActionRepository actionRepository,
            TravelClaimCalculationSnapshotRepository snapshotRepository,
            ClaimSupplementaryBillRepository supplementaryBillRepository,
            ClaimSupplementaryBillService supplementaryBillService,
            EmployeeRepository employeeRepository,
            ObjectMapper objectMapper,
            in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository legRepository,
            in.gov.jci.hrms.repository.TravelClaimDocumentRepository documentRepository,
            TravelClaimHrAssessmentService hrAssessments) {
        this.hrAssessments = hrAssessments;
        this.claimRepository = claimRepository;
        this.actionRepository = actionRepository;
        this.snapshotRepository = snapshotRepository;
        this.supplementaryBillRepository = supplementaryBillRepository;
        this.supplementaryBillService = supplementaryBillService;
        this.employeeRepository = employeeRepository;
        this.objectMapper = objectMapper;
        this.legRepository = legRepository;
        this.documentRepository = documentRepository;
    }

    // ---- Read -----------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<TravelClaimFinanceWorkspaceItem> listWorkspace(
            String claimRef, String employeeCode, String employeeName, String officeName,
            TravelClaimFinanceBillStatus financeBillStatus) {
        return claimRepository.findForFinanceWorkspace(WORKSPACE_VISIBLE).stream()
                .filter(c -> claimRef == null || claimRef.isBlank()
                        || (c.getClaimRef() != null && c.getClaimRef().toLowerCase().contains(claimRef.trim().toLowerCase())))
                .filter(c -> employeeCode == null || employeeCode.isBlank()
                        || c.getEmployeeCode().toLowerCase().contains(employeeCode.trim().toLowerCase()))
                .filter(c -> employeeName == null || employeeName.isBlank()
                        || c.getEmployee().getFullName().toLowerCase().contains(employeeName.trim().toLowerCase()))
                .filter(c -> officeName == null || officeName.isBlank()
                        || (c.getEmployee().getRegionalOffice() != null
                            && c.getEmployee().getRegionalOffice().getName().toLowerCase().contains(officeName.trim().toLowerCase())))
                .filter(c -> financeBillStatus == null || c.getFinanceBillStatus() == financeBillStatus)
                .map(this::toWorkspaceItem)
                .toList();
    }

    @Transactional(readOnly = true)
    public TravelClaimFinanceDetailResponse getDetail(Long claimId) {
        return toDetailResponse(requireClaim(claimId));
    }

    // ---- Examine (maker + checker) -----------------------------------------------

    @Transactional
    public TravelClaimFinanceDetailResponse addExamination(Long claimId, Long actorEmployeeId, String note) {
        // requireFinanceActionable already rejects a FINANCIALLY_APPROVED claim (status check), so
        // financeBillStatus can never be APPROVED here - the two fields are only ever set together.
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireFinanceActionable(claim);
        Employee actor = requireEmployee(actorEmployeeId);

        if (claim.getFinanceBillStatus() == TravelClaimFinanceBillStatus.PENDING_EXAMINATION) {
            claim.setFinanceBillStatus(TravelClaimFinanceBillStatus.UNDER_EXAMINATION);
        }
        claim.setFinanceBillStatusAt(Instant.now());
        claim.setFinanceBillStatusByEmployee(actor);
        claim.setFinanceExaminationNote(note);
        claimRepository.save(claim);

        recordAction(claim, TravelClaimActionType.FINANCE_EXAMINATION_NOTE, actor, claim.getStatus(), claim.getStatus(), note, null);
        return toDetailResponse(claim);
    }

    // ---- Return to HR (checker only) ---------------------------------------------

    @Transactional
    public TravelClaimFinanceDetailResponse returnToHr(Long claimId, Long actorEmployeeId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("A reason is required to return a claim to HR");
        }
        if (reason.length() > 4000) throw new BusinessRuleViolationException("Return comments must not exceed 4000 characters");
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireFinanceActionable(claim);
        if (claim.getFinanceBillStatus() == TravelClaimFinanceBillStatus.RETURNED_TO_HR) {
            throw new BusinessRuleViolationException("Claim " + claimId + " has already been returned to HR and is awaiting HR's re-forward");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        claim.setFinanceBillStatus(TravelClaimFinanceBillStatus.RETURNED_TO_HR);
        claim.setFinanceBillStatusAt(Instant.now());
        claim.setFinanceBillStatusByEmployee(actor);
        claim.setFinanceReturnReason(reason);
        claimRepository.save(claim);

        // Prior Finance notes and audit records are never overwritten - only financeReturnReason
        // and financeBillStatus change; the full history remains in travel_claim_actions.
        recordAction(claim, TravelClaimActionType.FINANCE_RETURN_TO_HR, actor, claim.getStatus(), claim.getStatus(), reason, null);
        return toDetailResponse(claim);
    }

    // ---- HR re-forward after resolving a Finance return (HR's own permission) ------

    @Transactional
    public TravelClaimFinanceDetailResponse hrReforward(Long claimId, Long actorEmployeeId, String remarks) {
        TravelClaim claim = requireClaimForUpdate(claimId);
        if (claim.getStatus() != TravelClaimStatus.HR_APPROVED || claim.getFinanceBillStatus() != TravelClaimFinanceBillStatus.RETURNED_TO_HR) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " cannot be re-forwarded to Finance - it has not been returned to HR by Finance");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        hrAssessments.requireCurrent(claim);
        claim.setFinanceBillStatus(TravelClaimFinanceBillStatus.PENDING_EXAMINATION);
        claim.setFinanceBillStatusAt(Instant.now());
        claim.setFinanceBillStatusByEmployee(actor);
        claimRepository.save(claim);

        recordAction(claim, TravelClaimActionType.HR_REFORWARD_TO_FINANCE, actor, claim.getStatus(), claim.getStatus(), remarks, null);
        return toDetailResponse(claim);
    }

    @Transactional
    public TravelClaimFinanceDetailResponse sanction(Long claimId, Long actorEmployeeId,
            in.gov.jci.hrms.dto.TravelClaimFinanceSanction.Request request) {
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireFinanceActionable(claim);
        if (claim.getFinanceBillStatus() == TravelClaimFinanceBillStatus.RETURNED_TO_HR)
            throw new BusinessRuleViolationException("The bill is with HR; it must be re-forwarded before Finance sanction");
        hrAssessments.requireCurrent(claim);
        var hr = hrAssessments.decode(claim.getHrAssessment());
        var ledger = TravelClaimFinanceSanctionValidator.validate(hr, actualRoadOptions(claimId), request, actorEmployeeId, Instant.now());
        claim.setFinanceSanctionDetail(toJson(ledger));
        var actualIds = ledger.lines().stream().filter(l -> l.actualFareSanctioned())
                .map(l -> Long.valueOf(l.key().substring("LEG:".length()))).toList();
        return approve(claimId, actorEmployeeId, ledger.netBeforeDeduction(),
                ledger.deductionAmount(), ledger.deductionReason(), ledger.remarks(), actualIds);
    }

    @Transactional(readOnly = true)
    public in.gov.jci.hrms.dto.TravelClaimFinanceSanction getSanctionDetail(Long claimId) {
        TravelClaim claim = requireClaim(claimId);
        if (!WORKSPACE_VISIBLE.contains(claim.getStatus())) throw new BusinessRuleViolationException("Bill is not in the Finance workspace");
        return claim.getFinanceSanctionDetail() == null ? null : sanctionLedger(claim);
    }

    private in.gov.jci.hrms.dto.TravelClaimFinanceSanction sanctionLedger(TravelClaim claim) {
        try { return objectMapper.readValue(claim.getFinanceSanctionDetail(), in.gov.jci.hrms.dto.TravelClaimFinanceSanction.class); }
        catch (Exception ex) { throw new BusinessRuleViolationException("Finance line-wise sanction could not be read"); }
    }

    // ---- Approve (checker only) ---------------------------------------------------

    @Transactional
    public TravelClaimFinanceDetailResponse approve(Long claimId, Long actorEmployeeId,
                                                      BigDecimal approvedNetClaim, BigDecimal deductionAmount,
                                                      String deductionReason, String remarks) {
        return approve(claimId, actorEmployeeId, approvedNetClaim, deductionAmount, deductionReason, remarks, List.of());
    }

    @Transactional
    public TravelClaimFinanceDetailResponse approve(Long claimId, Long actorEmployeeId,
            BigDecimal approvedNetClaim, BigDecimal deductionAmount, String deductionReason, String remarks,
            List<Long> actualRoadLegIds) {
        if (approvedNetClaim == null || approvedNetClaim.signum() < 0) {
            throw new BusinessRuleViolationException("approvedNetClaim is required and cannot be negative");
        }
        BigDecimal deduction = deductionAmount == null ? BigDecimal.ZERO : deductionAmount;
        if (deduction.signum() < 0) {
            throw new BusinessRuleViolationException("deductionAmount cannot be negative");
        }
        if (deduction.compareTo(approvedNetClaim) > 0) {
            throw new BusinessRuleViolationException("deductionAmount cannot exceed approvedNetClaim");
        }
        if (deduction.signum() > 0 && (deductionReason == null || deductionReason.isBlank())) {
            throw new BusinessRuleViolationException("A reason is required whenever a deduction/recovery is applied");
        }

        // requireFinanceActionable already rejects a FINANCIALLY_APPROVED claim (status check), so
        // financeBillStatus can never be APPROVED here - the two fields are only ever set together.
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireFinanceActionable(claim);
        if (claim.getFinanceBillStatus() == TravelClaimFinanceBillStatus.RETURNED_TO_HR) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " is currently returned to HR and cannot be approved until HR re-forwards it");
        }
        List<TravelRoadSettlement.ActualOption> options = actualRoadOptions(claimId);
        var selected = actualRoadLegIds == null ? List.<Long>of() : actualRoadLegIds;
        BigDecimal authorizedNet = null;
        if (!options.isEmpty() || !selected.isEmpty() || claim.getHrAssessment() != null) {
            if (claim.getHrAssessment() != null) hrAssessments.requireCurrent(claim);
            TravelClaimCalculationSnapshot snapshot = snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst()
                    .orElseThrow(() -> new BusinessRuleViolationException("A current calculation is required before road settlement approval"));
            if (snapshot.isHasIncompleteInput() || snapshot.isHasPolicyConfigurationGap() || snapshot.isHasNonAdmissibleItem()) {
                throw new BusinessRuleViolationException("Resolve calculation issues before Finance approval");
            }
            try {
                String currentRoad = TravelRoadSettlement.fingerprint(legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId),
                        leg -> documentRepository.existsByClaim_IdAndCategoryAndLeg_Id(claimId, "ROAD_TICKET", leg.getId()));
                var context = objectMapper.readTree(snapshot.getEmployeeContextSnapshot());
                if (context == null || !currentRoad.equals(context.path("roadInputFingerprint").asText())) throw new BusinessRuleViolationException("Road calculation is stale; return to HR for correction and recalculation");
            } catch (BusinessRuleViolationException e) { throw e; }
            catch (Exception e) { throw new BusinessRuleViolationException("Current road calculation evidence is unavailable; return to HR"); }
            BigDecimal baseline = claim.getHrAssessment() == null ? suggestedNetClaim(claim, snapshot.getGrandTotal())
                    : hrAssessments.decode(claim.getHrAssessment()).totals().netRecommended();
            authorizedNet = TravelRoadSettlement.authorizedNet(baseline, options, selected);
            if (claim.getHrAssessment() != null) {
                authorizedNet = authorizedNet.setScale(0, java.math.RoundingMode.HALF_UP);
                if (claim.getFinanceSanctionDetail() == null && approvedNetClaim.stripTrailingZeros().scale() > 0) throw new BusinessRuleViolationException("Finance sanctioned amount must be in whole rupees");
            }
            if (claim.getFinanceSanctionDetail() != null) authorizedNet = sanctionLedger(claim).netBeforeDeduction();
            if (approvedNetClaim.compareTo(authorizedNet) > 0) throw new BusinessRuleViolationException(
                    "Approved amount exceeds the ceiling-based net claim plus explicitly approved, bill-supported actual road fares");
        }
        Employee actor = requireEmployee(actorEmployeeId);
        BigDecimal netPayable = approvedNetClaim.subtract(deduction);
        if (claim.getHrAssessment() != null) netPayable = netPayable.setScale(0, java.math.RoundingMode.HALF_UP);
        if (claim.getFinanceSanctionDetail() != null) netPayable = sanctionLedger(claim).netPayable();
        TravelClaimStatus prev = claim.getStatus();

        claim.setFinanceBillStatus(TravelClaimFinanceBillStatus.APPROVED);
        claim.setFinanceBillStatusAt(Instant.now());
        claim.setFinanceBillStatusByEmployee(actor);
        claim.setFinanceApprovedNetClaim(approvedNetClaim);
        claim.setFinanceDeductionAmount(deduction.signum() > 0 ? deduction : null);
        claim.setFinanceDeductionReason(deduction.signum() > 0 ? deductionReason : null);
        claim.setFinanceNetPayableAmount(netPayable);
        claim.setStatus(TravelClaimStatus.FINANCIALLY_APPROVED);
        claimRepository.save(claim);

        Map<String, Object> approvalData = new LinkedHashMap<>();
        approvalData.put("approvedNetClaim", approvedNetClaim);
        approvalData.put("lineWiseSanction", claim.getFinanceSanctionDetail() == null ? null : sanctionLedger(claim));
        approvalData.put("hrVerification", claim.getHrAssessment() == null ? null : hrAssessments.decode(claim.getHrAssessment()));
        approvalData.put("actualRoadApprovals", options.stream().filter(o -> selected.contains(o.legId())).toList());
        approvalData.put("authorizedNetAfterActualRoadApprovals", authorizedNet);
        approvalData.put("deductionAmount", deduction);
        approvalData.put("deductionReason", deductionReason);
        approvalData.put("netPayableAmount", netPayable);
        recordAction(claim, TravelClaimActionType.FINANCIAL_APPROVE, actor, prev, TravelClaimStatus.FINANCIALLY_APPROVED,
                remarks, toJson(approvalData));

        if (netPayable.signum() > 0) {
            ClaimSupplementaryBill bill = supplementaryBillService.createFor(
                    ClaimSupplementaryBill.TADA_REIMBURSEMENT, claim.getId(), claim.getClaimRef(),
                    claim.getEmployee(), netPayable, actor);
            recordAction(claim, TravelClaimActionType.FINANCE_PAYMENT_RECORD_CREATED, actor,
                    TravelClaimStatus.FINANCIALLY_APPROVED, TravelClaimStatus.FINANCIALLY_APPROVED,
                    null, toJson(Map.of("supplementaryBillId", bill.getId())));
        }

        return toDetailResponse(claim);
    }

    @Transactional(readOnly = true)
    public List<TravelRoadSettlement.ActualOption> actualRoadOptions(Long claimId) {
        TravelClaim claim = requireClaim(claimId);
        if (!WORKSPACE_VISIBLE.contains(claim.getStatus())) throw new BusinessRuleViolationException("Claim is not in the Finance workspace");
        var snapshot = snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst();
        in.gov.jci.hrms.dto.TravelClaimRoadLocalTourDetail detail = null;
        if (snapshot.isPresent() && snapshot.get().getRoadLocalTourDetail() != null) {
            try { detail = objectMapper.readValue(snapshot.get().getRoadLocalTourDetail(), in.gov.jci.hrms.dto.TravelClaimRoadLocalTourDetail.class); }
            catch (Exception ignored) { /* Missing/legacy detail cannot authorize actual fare. */ }
        }
        var rows = detail == null || detail.road() == null ? List.<in.gov.jci.hrms.dto.TravelClaimRoadLegCalculation>of() : detail.road();
        final var roadRows = rows;
        return legRepository.findByClaim_IdOrderBySequenceNoAsc(claimId).stream()
                .filter(leg -> TravelRoadSettlement.isTaxiOrAuto(leg) && !leg.isOfficeArranged())
                .map(leg -> {
                    var row = roadRows.stream().filter(r -> leg.getId().equals(r.legId()) && "RESOLVED".equals(r.state())).findFirst();
                    BigDecimal ceiling = row.map(r -> r.ceilingAmount() != null ? r.ceilingAmount() : r.eligibleAmount()).orElse(null);
                    return new TravelRoadSettlement.ActualOption(leg.getId(), leg.getSequenceNo(), leg.getRoadVehicleType(), ceiling,
                            leg.getFareAmount(), leg.isActualFareClaim() && !leg.isSelfVehicleMileageClaim(),
                            documentRepository.existsByClaim_IdAndCategoryAndLeg_Id(claimId, "ROAD_TICKET", leg.getId()),
                            claim.getHrAssessment() == null ? row.map(r -> r.eligibleAmount()).orElse(null)
                                    : hrAssessments.decode(claim.getHrAssessment()).lines().stream()
                                        .filter(l -> ("LEG:" + leg.getId()).equals(l.key())).map(l -> l.recommendedAmount()).findFirst().orElse(null));
                }).toList();
    }

    // ---- Helpers ----------------------------------------------------------------

    private void requireFinanceActionable(TravelClaim claim) {
        if (!FINANCE_ACTIONABLE.contains(claim.getStatus())) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " is not eligible for Finance Bill Examination in status " + claim.getStatus()
                            + " - only an HR-forwarded (HR_APPROVED) claim is eligible");
        }
    }

    TravelClaim requireClaim(Long id) {
        return claimRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + id));
    }

    private TravelClaim requireClaimForUpdate(Long id) {
        return claimRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + id));
    }

    private Employee requireEmployee(Long employeeId) {
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Could not resolve the authenticated Finance actor");
        }
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessRuleViolationException("Employee not found: " + employeeId));
    }

    private void recordAction(TravelClaim claim, TravelClaimActionType actionType, Employee actor,
                               TravelClaimStatus from, TravelClaimStatus to, String reason, String supplementaryData) {
        TravelClaimAction action = new TravelClaimAction();
        action.setClaim(claim);
        action.setActionType(actionType);
        action.setActorEmployeeId(actor.getId());
        action.setActorEmployeeCode(actor.getEmployeeCode());
        action.setFromStatus(from);
        action.setToStatus(to);
        action.setActionReason(reason);
        action.setSupplementaryData(supplementaryData);
        actionRepository.save(action);
    }

    private String toJson(Object data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (Exception e) {
            return null;
        }
    }

    private BigDecimal latestGrandTotal(Long claimId) {
        return snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream()
                .findFirst().map(TravelClaimCalculationSnapshot::getGrandTotal).orElse(null);
    }

    private Instant hrForwardedAt(Long claimId) {
        return actionRepository.findTopByClaim_IdAndActionTypeInOrderByActedAtDesc(claimId, FORWARD_ACTION_TYPES)
                .map(TravelClaimAction::getActedAt).orElse(null);
    }

    private BigDecimal suggestedNetClaim(TravelClaim claim, BigDecimal grandTotal) {
        if (claim.getHrAssessment() != null) return hrAssessments.decode(claim.getHrAssessment()).totals()
                .netRecommended().setScale(0, java.math.RoundingMode.HALF_UP);
        if (grandTotal == null) {
            return null;
        }
        return grandTotal.subtract(claim.getAdvanceReceived() == null ? BigDecimal.ZERO : claim.getAdvanceReceived());
    }

    private TravelClaimFinancePaymentStatus paymentStatus(Long claimId) {
        Optional<ClaimSupplementaryBill> bill = supplementaryBillRepository.findByIdempotencyKey(
                ClaimSupplementaryBill.TADA_REIMBURSEMENT + ":" + claimId);
        if (bill.isEmpty()) {
            return null;
        }
        ClaimSupplementaryBill b = bill.get();
        return new TravelClaimFinancePaymentStatus(
                b.getId(), b.getStatus().name(), b.isPayeeVerified(),
                b.getPaymentPreparer().getEmployeeCode(),
                b.getAuthorizer() != null ? b.getAuthorizer().getEmployeeCode() : null,
                b.getPaymentReference(), b.getPaymentDate(), b.getFailureReason(),
                b.getCorrectionReference(), b.getUpdatedAt());
    }

    private TravelClaimFinanceWorkspaceItem toWorkspaceItem(TravelClaim claim) {
        Employee e = claim.getEmployee();
        BigDecimal grandTotal = latestGrandTotal(claim.getId());
        return new TravelClaimFinanceWorkspaceItem(
                claim.getId(), claim.getClaimRef(), claim.getEmployeeCode(), e.getFullName(),
                e.getDesignation() != null ? e.getDesignation().getTitle() : null,
                e.getRegionalOffice() != null ? e.getRegionalOffice().getName() : null,
                claim.getStatus().name(), claim.getFinanceBillStatus().name(),
                grandTotal, claim.getAdvanceReceived(), suggestedNetClaim(claim, grandTotal),
                claim.getFinanceApprovedNetClaim(), claim.getFinanceNetPayableAmount(),
                claim.getSubmittedAt(), hrForwardedAt(claim.getId()), claim.getFinanceBillStatusAt());
    }

    private TravelClaimFinanceDetailResponse toDetailResponse(TravelClaim claim) {
        Employee e = claim.getEmployee();
        TravelClaimCalculationSnapshot snapshot = snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(claim.getId())
                .stream().findFirst().orElse(null);
        BigDecimal grandTotal = snapshot != null ? snapshot.getGrandTotal() : null;
        return new TravelClaimFinanceDetailResponse(
                claim.getId(), claim.getClaimRef(), claim.getEmployeeCode(), e.getFullName(),
                e.getDesignation() != null ? e.getDesignation().getTitle() : null,
                e.getRegionalOffice() != null ? e.getRegionalOffice().getName() : null,
                claim.getStatus().name(),
                claim.getTourStartDate(), claim.getTourEndDate(), claim.getTourNature(),
                claim.getFromStation(), claim.getToStation(), claim.getAdvanceReceived(),
                snapshot != null ? snapshot.getId() : null, snapshot != null ? snapshot.getSnapshotVersion() : null,
                snapshot != null ? snapshot.getJourneyComponentTotal() : null,
                snapshot != null ? snapshot.getRoadComponentTotal() : null,
                snapshot != null ? snapshot.getLocalTourComponentTotal() : null,
                snapshot != null ? snapshot.getAccommodationComponentTotal() : null,
                snapshot != null ? snapshot.getDaComponentTotal() : null,
                grandTotal, suggestedNetClaim(claim, grandTotal),
                claim.getPhysicalBillStatus().name(), claim.getPhysicalBillStatusAt(),
                claim.getPhysicalBillStatusByEmployee() != null ? claim.getPhysicalBillStatusByEmployee().getEmployeeCode() : null,
                claim.getPhysicalBillCheckCompletedAt(),
                claim.getFinanceBillStatus().name(), claim.getFinanceBillStatusAt(),
                claim.getFinanceBillStatusByEmployee() != null ? claim.getFinanceBillStatusByEmployee().getEmployeeCode() : null,
                claim.getFinanceExaminationNote(), claim.getFinanceReturnReason(),
                claim.getFinanceApprovedNetClaim(), claim.getFinanceDeductionAmount(), claim.getFinanceDeductionReason(),
                claim.getFinanceNetPayableAmount(),
                paymentStatus(claim.getId()),
                claim.getSubmittedAt(), claim.getVersion());
    }
}
