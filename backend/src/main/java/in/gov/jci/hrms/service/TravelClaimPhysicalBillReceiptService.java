package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptRequest;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptResponse;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillWorkspaceItem;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.entity.TravelClaimPhysicalBillStatus;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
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
import java.util.Set;

/**
 * TA4: HR Bill Receipt and Verification workspace. Tracks whether the employee's signed physical
 * Claim Bill and original invoices/tickets have reached HR Bill Section - a physical-document
 * custody checkpoint, deliberately separate from (and never itself mutating) TA2's calculation
 * snapshot or TA3's facts. The only workflow-status transition this service performs is the
 * "forward to Finance" action (SUBMITTED -&gt; HR_APPROVED), and only once the physical bill is
 * RECEIVED and the check is confirmed complete.
 *
 * <p>Maker/checker split, enforced by the controller's permission gates (not re-checked here):
 * HR_MAKER_BILL records receipt; only HR_ADMIN_BILL/HR_ADMIN may revoke, confirm, or forward.
 */
@Service
public class TravelClaimPhysicalBillReceiptService {

    /** Only a SUBMITTED claim may have its physical-bill receipt recorded, revoked, confirmed, or forwarded. */
    private static final Set<TravelClaimStatus> RECEIPT_ACTIONABLE = Set.of(TravelClaimStatus.SUBMITTED);

    /** Statuses visible in the workspace listing - includes HR_APPROVED so forwarded claims remain visible for audit. */
    private static final Set<TravelClaimStatus> WORKSPACE_VISIBLE = Set.of(TravelClaimStatus.SUBMITTED, TravelClaimStatus.HR_APPROVED);

    private final TravelClaimRepository claimRepository;
    private final TravelClaimActionRepository actionRepository;
    private final TravelClaimCalculationSnapshotRepository snapshotRepository;
    private final EmployeeRepository employeeRepository;
    private final ObjectMapper objectMapper;
    private final TravelClaimHrAssessmentService hrAssessments;

    public TravelClaimPhysicalBillReceiptService(
            TravelClaimRepository claimRepository,
            TravelClaimActionRepository actionRepository,
            TravelClaimCalculationSnapshotRepository snapshotRepository,
            EmployeeRepository employeeRepository,
            ObjectMapper objectMapper, TravelClaimHrAssessmentService hrAssessments) {
        this.hrAssessments = hrAssessments;
        this.claimRepository = claimRepository;
        this.actionRepository = actionRepository;
        this.snapshotRepository = snapshotRepository;
        this.employeeRepository = employeeRepository;
        this.objectMapper = objectMapper;
    }

    // ---- Read -----------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<TravelClaimPhysicalBillWorkspaceItem> listWorkspace(
            String claimRef, String employeeCode, String employeeName, String officeName,
            TravelClaimPhysicalBillStatus physicalBillStatus) {
        return claimRepository.findForPhysicalBillWorkspace(WORKSPACE_VISIBLE).stream()
                .filter(c -> claimRef == null || claimRef.isBlank()
                        || (c.getClaimRef() != null && c.getClaimRef().toLowerCase().contains(claimRef.trim().toLowerCase())))
                .filter(c -> employeeCode == null || employeeCode.isBlank()
                        || c.getEmployeeCode().toLowerCase().contains(employeeCode.trim().toLowerCase()))
                .filter(c -> employeeName == null || employeeName.isBlank()
                        || c.getEmployee().getFullName().toLowerCase().contains(employeeName.trim().toLowerCase()))
                .filter(c -> officeName == null || officeName.isBlank()
                        || (c.getEmployee().getRegionalOffice() != null
                            && c.getEmployee().getRegionalOffice().getName().toLowerCase().contains(officeName.trim().toLowerCase())))
                .filter(c -> physicalBillStatus == null || c.getPhysicalBillStatus() == physicalBillStatus)
                .map(this::toWorkspaceItem)
                .toList();
    }

    @Transactional(readOnly = true)
    public TravelClaimPhysicalBillReceiptResponse getReceipt(Long claimId) {
        return toReceiptResponse(requireClaim(claimId));
    }

    // ---- Record (maker) ---------------------------------------------------------

    @Transactional
    public TravelClaimPhysicalBillReceiptResponse record(Long claimId, Long actorEmployeeId, TravelClaimPhysicalBillReceiptRequest req) {
        TravelClaimPhysicalBillStatus decision = parseDecision(req == null ? null : req.decision());
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireReceiptActionable(claim);
        if (claim.getPhysicalBillStatus() != TravelClaimPhysicalBillStatus.PENDING) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " already has a recorded physical-bill decision (" + claim.getPhysicalBillStatus()
                            + ") - use the revoke action to correct it before re-recording");
        }
        Employee actor = requireEmployee(actorEmployeeId);
        Instant now = Instant.now();

        claim.setPhysicalBillStatus(decision);
        claim.setPhysicalBillStatusAt(now);
        claim.setPhysicalBillStatusByEmployee(actor);
        claim.setPhysicalBillRemarks(req.remarks());
        claimRepository.save(claim);

        recordAction(claim,
                decision == TravelClaimPhysicalBillStatus.RECEIVED
                        ? TravelClaimActionType.PHYSICAL_BILL_RECEIVE : TravelClaimActionType.PHYSICAL_BILL_NOT_RECEIVED,
                actor, claim.getStatus(), claim.getStatus(), req.remarks(),
                toJson(Map.of("newPhysicalBillStatus", decision.name())));

        return toReceiptResponse(claim);
    }

    // ---- Revoke / correct (checker) ---------------------------------------------

    @Transactional
    public TravelClaimPhysicalBillReceiptResponse revoke(Long claimId, Long actorEmployeeId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("A correction reason is required to revoke a physical-bill receipt decision");
        }
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireReceiptActionable(claim);
        if (claim.getPhysicalBillStatus() == TravelClaimPhysicalBillStatus.PENDING) {
            throw new BusinessRuleViolationException("Claim " + claimId + " has no recorded physical-bill decision to revoke");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        Map<String, Object> oldState = new LinkedHashMap<>();
        oldState.put("oldPhysicalBillStatus", claim.getPhysicalBillStatus().name());
        oldState.put("oldPhysicalBillStatusAt", claim.getPhysicalBillStatusAt());
        oldState.put("oldPhysicalBillStatusByEmployeeCode",
                claim.getPhysicalBillStatusByEmployee() != null ? claim.getPhysicalBillStatusByEmployee().getEmployeeCode() : null);
        oldState.put("oldPhysicalBillRemarks", claim.getPhysicalBillRemarks());
        oldState.put("wasCheckCompleted", claim.getPhysicalBillCheckCompletedAt() != null);

        claim.setPhysicalBillStatus(TravelClaimPhysicalBillStatus.PENDING);
        claim.setPhysicalBillStatusAt(null);
        claim.setPhysicalBillStatusByEmployee(null);
        claim.setPhysicalBillRemarks(null);
        claim.setPhysicalBillCheckCompletedAt(null);
        claim.setPhysicalBillCheckCompletedByEmployee(null);
        claimRepository.save(claim);

        recordAction(claim, TravelClaimActionType.PHYSICAL_BILL_REVOKE, actor, claim.getStatus(), claim.getStatus(),
                reason, toJson(oldState));

        return toReceiptResponse(claim);
    }

    // ---- Confirm check complete (checker) ----------------------------------------

    @Transactional
    public TravelClaimPhysicalBillReceiptResponse confirmCheckComplete(Long claimId, Long actorEmployeeId) {
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireReceiptActionable(claim);
        if (claim.getPhysicalBillStatus() != TravelClaimPhysicalBillStatus.RECEIVED) {
            throw new BusinessRuleViolationException(
                    "The physical bill must be recorded as RECEIVED before the HR check can be confirmed complete");
        }
        if (claim.getPhysicalBillCheckCompletedAt() != null) {
            throw new BusinessRuleViolationException("Claim " + claimId + "'s physical-document check is already confirmed complete");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        claim.setPhysicalBillCheckCompletedAt(Instant.now());
        claim.setPhysicalBillCheckCompletedByEmployee(actor);
        claimRepository.save(claim);

        recordAction(claim, TravelClaimActionType.PHYSICAL_BILL_CHECK_COMPLETE, actor, claim.getStatus(), claim.getStatus(), null, null);

        return toReceiptResponse(claim);
    }

    // ---- Forward to Finance (checker) --------------------------------------------

    @Transactional
    public TravelClaimPhysicalBillReceiptResponse forwardToFinance(Long claimId, Long actorEmployeeId, String remarks) {
        TravelClaim claim = requireClaimForUpdate(claimId);
        requireReceiptActionable(claim);
        if (claim.getPhysicalBillStatus() != TravelClaimPhysicalBillStatus.RECEIVED) {
            throw new BusinessRuleViolationException("Claim " + claimId + " cannot be forwarded to Finance - the physical bill is not RECEIVED");
        }
        if (claim.getPhysicalBillCheckCompletedAt() == null) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " cannot be forwarded to Finance - the physical-document check has not been confirmed complete");
        }
        hrAssessments.requireCurrent(claim);
        Employee actor = requireEmployee(actorEmployeeId);
        TravelClaimStatus prev = claim.getStatus();

        claim.setStatus(TravelClaimStatus.HR_APPROVED);
        claimRepository.save(claim);

        recordAction(claim, TravelClaimActionType.HR_APPROVE, actor, prev, TravelClaimStatus.HR_APPROVED, remarks, null);

        return toReceiptResponse(claim);
    }

    // ---- Helpers ----------------------------------------------------------------

    private TravelClaimPhysicalBillStatus parseDecision(String decision) {
        if (decision == null) {
            throw new BusinessRuleViolationException("decision is required and must be RECEIVED or NOT_RECEIVED");
        }
        try {
            TravelClaimPhysicalBillStatus parsed = TravelClaimPhysicalBillStatus.valueOf(decision.trim());
            if (parsed == TravelClaimPhysicalBillStatus.PENDING) {
                throw new IllegalArgumentException();
            }
            return parsed;
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleViolationException("decision must be RECEIVED or NOT_RECEIVED");
        }
    }

    private void requireReceiptActionable(TravelClaim claim) {
        if (!RECEIPT_ACTIONABLE.contains(claim.getStatus())) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " is not eligible for physical-bill receipt actions in status " + claim.getStatus()
                            + " - only a SUBMITTED claim is eligible");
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
            throw new BusinessRuleViolationException("Could not resolve the authenticated HR actor");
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
                .findFirst()
                .map(TravelClaimCalculationSnapshot::getGrandTotal)
                .orElse(null);
    }

    private TravelClaimPhysicalBillWorkspaceItem toWorkspaceItem(TravelClaim claim) {
        Employee e = claim.getEmployee();
        return new TravelClaimPhysicalBillWorkspaceItem(
                claim.getId(), claim.getClaimRef(), claim.getEmployeeCode(), e.getFullName(),
                e.getDesignation() != null ? e.getDesignation().getTitle() : null,
                e.getRegionalOffice() != null ? e.getRegionalOffice().getName() : null,
                claim.getStatus().name(), claim.getPhysicalBillStatus().name(),
                latestGrandTotal(claim.getId()),
                claim.getCreatedAt(), claim.getSubmittedAt(), claim.getPhysicalBillStatusAt(),
                claim.getPhysicalBillCheckCompletedAt(),
                claim.getFinanceBillStatus() == null ? null : claim.getFinanceBillStatus().name(), claim.getFinanceReturnReason());
    }

    private TravelClaimPhysicalBillReceiptResponse toReceiptResponse(TravelClaim claim) {
        return new TravelClaimPhysicalBillReceiptResponse(
                claim.getId(), claim.getClaimRef(), claim.getEmployeeCode(), claim.getEmployee().getFullName(),
                claim.getStatus().name(),
                claim.getPhysicalBillStatus().name(), claim.getPhysicalBillStatusAt(),
                claim.getPhysicalBillStatusByEmployee() != null ? claim.getPhysicalBillStatusByEmployee().getEmployeeCode() : null,
                claim.getPhysicalBillRemarks(),
                claim.getPhysicalBillCheckCompletedAt(),
                claim.getPhysicalBillCheckCompletedByEmployee() != null ? claim.getPhysicalBillCheckCompletedByEmployee().getEmployeeCode() : null,
                claim.getSubmittedAt(), claim.getVersion());
    }
}
