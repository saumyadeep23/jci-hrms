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

    public TravelClaimFinanceApprovalService(
            TravelClaimRepository claimRepository,
            TravelClaimActionRepository actionRepository,
            TravelClaimCalculationSnapshotRepository snapshotRepository,
            ClaimSupplementaryBillRepository supplementaryBillRepository,
            ClaimSupplementaryBillService supplementaryBillService,
            EmployeeRepository employeeRepository,
            ObjectMapper objectMapper) {
        this.claimRepository = claimRepository;
        this.actionRepository = actionRepository;
        this.snapshotRepository = snapshotRepository;
        this.supplementaryBillRepository = supplementaryBillRepository;
        this.supplementaryBillService = supplementaryBillService;
        this.employeeRepository = employeeRepository;
        this.objectMapper = objectMapper;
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
        // requireFinanceActionable already rejects a FINANCIALLY_APPROVED claim (status check), so
        // financeBillStatus can never be APPROVED here - the two fields are only ever set together.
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

        claim.setFinanceBillStatus(TravelClaimFinanceBillStatus.PENDING_EXAMINATION);
        claim.setFinanceBillStatusAt(Instant.now());
        claim.setFinanceBillStatusByEmployee(actor);
        claimRepository.save(claim);

        recordAction(claim, TravelClaimActionType.HR_REFORWARD_TO_FINANCE, actor, claim.getStatus(), claim.getStatus(), remarks, null);
        return toDetailResponse(claim);
    }

    // ---- Approve (checker only) ---------------------------------------------------

    @Transactional
    public TravelClaimFinanceDetailResponse approve(Long claimId, Long actorEmployeeId,
                                                      BigDecimal approvedNetClaim, BigDecimal deductionAmount,
                                                      String deductionReason, String remarks) {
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
        Employee actor = requireEmployee(actorEmployeeId);
        BigDecimal netPayable = approvedNetClaim.subtract(deduction);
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
        approvalData.put("deductionAmount", deduction);
        approvalData.put("deductionReason", deductionReason);
        approvalData.put("netPayableAmount", netPayable);
        recordAction(claim, TravelClaimActionType.FINANCIAL_APPROVE, actor, prev, TravelClaimStatus.FINANCIALLY_APPROVED,
                remarks, toJson(approvalData));

        ClaimSupplementaryBill bill = supplementaryBillService.createFor(
                ClaimSupplementaryBill.TADA_REIMBURSEMENT, claim.getId(), claim.getClaimRef(),
                claim.getEmployee(), netPayable, actor);
        recordAction(claim, TravelClaimActionType.FINANCE_PAYMENT_RECORD_CREATED, actor,
                TravelClaimStatus.FINANCIALLY_APPROVED, TravelClaimStatus.FINANCIALLY_APPROVED,
                null, toJson(Map.of("supplementaryBillId", bill.getId())));

        return toDetailResponse(claim);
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

    private String toJson(Map<String, Object> data) {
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
                b.getMaker().getEmployeeCode(),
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
