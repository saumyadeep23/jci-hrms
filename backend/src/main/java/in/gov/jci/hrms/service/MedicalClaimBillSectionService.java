package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimActionResponse;
import in.gov.jci.hrms.dto.MedicalClaimAdmissibilityLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillSectionDetailResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillSectionWorkspaceItem;
import in.gov.jci.hrms.dto.MedicalClaimDocumentResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimAction;
import in.gov.jci.hrms.entity.MedicalClaimActionType;
import in.gov.jci.hrms.entity.MedicalClaimAdmissibilityLine;
import in.gov.jci.hrms.entity.MedicalPhysicalBillStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimActionRepository;
import in.gov.jci.hrms.repository.MedicalClaimAdmissibilityLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionRepository;
import org.springframework.stereotype.Service;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * MED-5: Bill Section Scrutiny &amp; HR Approval. Mirrors {@code TravelClaimPhysicalBillReceiptService}'s
 * physical-document custody checkpoint, plus the per-line HR-allowed-amount override
 * MEDICAL_WORKFLOW_REQUIREMENTS.md point 5 asks for (TA/DA has no equivalent - its entitlement is
 * computed, not reviewer-adjusted). Only a SUBMITTED claim is actionable; forwarding advances it to
 * VERIFIED_BY_HR, Finance's (MED-6) queue.
 */
@Service
public class MedicalClaimBillSectionService {

    private final MedicalClaimRepository claimRepository;
    private final MedicalClaimActionRepository actionRepository;
    private final MedicalClaimAdmissibilityLineRepository admissibilityLineRepository;
    private final MedicalClaimSubmissionRepository submissionRepository;
    private final MedicalClaimDocumentRepository documentRepository;
    private final EmployeeRepository employeeRepository;
    private final MedicalInvoiceIdentityService invoiceIdentityService;

    public MedicalClaimBillSectionService(MedicalClaimRepository claimRepository, MedicalClaimActionRepository actionRepository,
                                           MedicalClaimAdmissibilityLineRepository admissibilityLineRepository,
                                           MedicalClaimSubmissionRepository submissionRepository,
                                           MedicalClaimDocumentRepository documentRepository, EmployeeRepository employeeRepository,
                                           MedicalInvoiceIdentityService invoiceIdentityService) {
        this.claimRepository = claimRepository;
        this.actionRepository = actionRepository;
        this.admissibilityLineRepository = admissibilityLineRepository;
        this.submissionRepository = submissionRepository;
        this.documentRepository = documentRepository;
        this.employeeRepository = employeeRepository;
        this.invoiceIdentityService = invoiceIdentityService;
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimBillSectionWorkspaceItem> listWorkspace() {
        return listWorkspace((root, query, cb) -> cb.conjunction());
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimBillSectionWorkspaceItem> listWorkspace(Specification<MedicalClaim> scope) {
        Specification<MedicalClaim> queue = (root, query, cb) -> cb.or(
                cb.equal(root.get("status"), ReimbursementClaimStatus.SUBMITTED),
                cb.and(cb.equal(root.get("status"), ReimbursementClaimStatus.VERIFIED_BY_HR),
                        cb.equal(root.get("financeBillStatus"), in.gov.jci.hrms.entity.MedicalFinanceBillStatus.RETURNED_TO_BILL_SECTION)));
        List<MedicalClaim> visible = claimRepository.findAll(scope.and(queue), Sort.by("createdAt").ascending());
        return visible.stream().map(MedicalClaimBillSectionWorkspaceItem::from).toList();
    }

    @Transactional(readOnly = true)
    public MedicalClaimBillSectionDetailResponse getDetail(Long claimId) {
        MedicalClaim claim = requireClaim(claimId);
        return toDetail(claim);
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimActionResponse> history(Long claimId) {
        return actionRepository.findByClaim_IdOrderByActedAtAsc(claimId).stream()
                .map(MedicalClaimActionResponse::from).toList();
    }

    // ---- Maker: record physical receipt ----

    @Transactional
    public MedicalClaimBillSectionDetailResponse recordPhysicalReceipt(Long claimId, Long actorEmployeeId, String decision, String remarks) {
        MedicalPhysicalBillStatus parsed = parseDecision(decision);
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        if (claim.getPhysicalBillStatus() != MedicalPhysicalBillStatus.PENDING) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " already has a recorded physical-bill decision - use revoke first");
        }
        Employee actor = requireEmployee(actorEmployeeId);
        Instant now = Instant.now();

        claim.setPhysicalBillStatus(parsed);
        claim.setPhysicalBillStatusAt(now);
        claim.setPhysicalBillStatusByEmployee(actor);
        claim.setPhysicalBillRemarks(remarks);
        claimRepository.save(claim);

        recordAction(claim, parsed == MedicalPhysicalBillStatus.RECEIVED
                ? MedicalClaimActionType.PHYSICAL_BILL_RECEIVE : MedicalClaimActionType.PHYSICAL_BILL_NOT_RECEIVED,
                actor, claim.getStatus(), claim.getStatus(), remarks);

        return toDetail(claim);
    }

    // ---- Checker: revoke/correct ----

    @Transactional
    public MedicalClaimBillSectionDetailResponse revokePhysicalReceipt(Long claimId, Long actorEmployeeId, String reason) {
        requireReason(reason);
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        if (claim.getPhysicalBillStatus() == MedicalPhysicalBillStatus.PENDING) {
            throw new BusinessRuleViolationException("Claim " + claimId + " has no recorded physical-bill decision to revoke");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        claim.setPhysicalBillStatus(MedicalPhysicalBillStatus.PENDING);
        claim.setPhysicalBillStatusAt(null);
        claim.setPhysicalBillStatusByEmployee(null);
        claim.setPhysicalBillRemarks(null);
        claim.setPhysicalBillCheckCompletedAt(null);
        claim.setPhysicalBillCheckCompletedByEmployee(null);
        claimRepository.save(claim);

        recordAction(claim, MedicalClaimActionType.PHYSICAL_BILL_REVOKE, actor, claim.getStatus(), claim.getStatus(), reason);
        return toDetail(claim);
    }

    @Transactional
    public MedicalClaimBillSectionDetailResponse confirmCheckComplete(Long claimId, Long actorEmployeeId) {
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        if (claim.getPhysicalBillStatus() != MedicalPhysicalBillStatus.RECEIVED) {
            throw new BusinessRuleViolationException("The physical bill must be RECEIVED before the check can be confirmed complete");
        }
        if (claim.getPhysicalBillCheckCompletedAt() != null) {
            throw new BusinessRuleViolationException("Claim " + claimId + "'s document check is already confirmed complete");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        claim.setPhysicalBillCheckCompletedAt(Instant.now());
        claim.setPhysicalBillCheckCompletedByEmployee(actor);
        claimRepository.save(claim);

        recordAction(claim, MedicalClaimActionType.PHYSICAL_BILL_CHECK_COMPLETE, actor, claim.getStatus(), claim.getStatus(), null);
        return toDetail(claim);
    }

    // ---- Checker: per-line HR-allowed-amount override ----

    /** Never clamps to the system ceiling - only to the claimed amount. The reference is a guide, not an absolute limit. */
    @Transactional
    public MedicalClaimBillSectionDetailResponse overrideLine(Long claimId, Long admissibilityLineId, Long actorEmployeeId,
                                                               BigDecimal hrAllowedAmount, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("A reason is required for a line-level override");
        }
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        MedicalClaimAdmissibilityLine line = admissibilityLineRepository.findById(admissibilityLineId)
                .orElseThrow(() -> new BusinessRuleViolationException("Admissibility line " + admissibilityLineId + " not found"));
        if (!line.getSubmissionLine().getSubmission().getClaim().getId().equals(claimId)) {
            throw new BusinessRuleViolationException("Admissibility line " + admissibilityLineId + " does not belong to claim " + claimId);
        }
        if (hrAllowedAmount.signum() < 0 || hrAllowedAmount.compareTo(line.getClaimedAmount()) > 0) {
            throw new BusinessRuleViolationException("hrAllowedAmount must be between 0 and the claimed amount (" + line.getClaimedAmount() + ")");
        }
        Employee actor = requireEmployee(actorEmployeeId);

        line.recordHrDecision(hrAllowedAmount, reason, actor, Instant.now());

        recordAction(claim, MedicalClaimActionType.HR_LINE_OVERRIDE, actor, claim.getStatus(), claim.getStatus(), reason);
        return toDetail(claim);
    }

    // ---- Checker: return to employee ----

    @Transactional
    public MedicalClaimBillSectionDetailResponse returnToEmployee(Long claimId, Long actorEmployeeId, String reason) {
        requireReason(reason);
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        Employee actor = requireEmployee(actorEmployeeId);
        ReimbursementClaimStatus prev = claim.getStatus();

        claim.setStatus(ReimbursementClaimStatus.DRAFT);
        claim.setPhysicalBillStatus(MedicalPhysicalBillStatus.PENDING);
        claim.setPhysicalBillStatusAt(null);
        claim.setPhysicalBillStatusByEmployee(null);
        claim.setPhysicalBillRemarks(null);
        claim.setPhysicalBillCheckCompletedAt(null);
        claim.setPhysicalBillCheckCompletedByEmployee(null);
        claimRepository.save(claim);

        recordAction(claim, MedicalClaimActionType.HR_RETURN_TO_EMPLOYEE, actor, prev, ReimbursementClaimStatus.DRAFT, reason);
        return toDetail(claim);
    }

    // ---- Checker: forward to Finance ----

    @Transactional
    public MedicalClaimBillSectionDetailResponse forwardToFinance(Long claimId, Long actorEmployeeId, String remarks) {
        MedicalClaim claim = requireClaimForUpdate(claimId);
        boolean firstForward = claim.getStatus() == ReimbursementClaimStatus.SUBMITTED;
        boolean reforward = claim.getStatus() == ReimbursementClaimStatus.VERIFIED_BY_HR
                && claim.getFinanceBillStatus() == in.gov.jci.hrms.entity.MedicalFinanceBillStatus.RETURNED_TO_BILL_SECTION;
        if (!firstForward && !reforward) {
            throw new BusinessRuleViolationException(
                    "Claim " + claimId + " is not eligible to be forwarded to Finance in status " + claim.getStatus());
        }
        if (claim.getPhysicalBillStatus() != MedicalPhysicalBillStatus.RECEIVED) {
            throw new BusinessRuleViolationException("Claim " + claimId + " cannot be forwarded - the physical bill is not RECEIVED");
        }
        if (claim.getPhysicalBillCheckCompletedAt() == null) {
            throw new BusinessRuleViolationException("Claim " + claimId + " cannot be forwarded - the document check is not confirmed complete");
        }
        List<MedicalClaimAdmissibilityLine> lines = currentAdmissibilityLines(claim);
        if (lines.isEmpty() || lines.stream().anyMatch(l -> l.getHrAllowedAmount() == null)) {
            throw new BusinessRuleViolationException("Claim " + claimId + " cannot be forwarded - every line needs an HR-allowed-amount decision");
        }
        Employee actor = requireEmployee(actorEmployeeId);
        ReimbursementClaimStatus prev = claim.getStatus();

        BigDecimal totalAllowed = lines.stream().map(MedicalClaimAdmissibilityLine::getHrAllowedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        claim.setTotalAllowedAmount(totalAllowed);
        claim.setVerifiedBy(actor.getEmployeeCode());
        claim.setStatus(ReimbursementClaimStatus.VERIFIED_BY_HR);
        if (reforward) {
            claim.setFinanceBillStatus(in.gov.jci.hrms.entity.MedicalFinanceBillStatus.PENDING_EXAMINATION);
            claim.setFinanceReturnReason(null);
        }
        claimRepository.save(claim);

        MedicalClaimActionType actionType = reforward ? MedicalClaimActionType.HR_REFORWARD_TO_FINANCE : MedicalClaimActionType.HR_FORWARD_TO_FINANCE;
        recordAction(claim, actionType, actor, prev, ReimbursementClaimStatus.VERIFIED_BY_HR, remarks);
        return toDetail(claim);
    }

    // ---- Checker: reject ----

    @Transactional
    public MedicalClaimBillSectionDetailResponse reject(Long claimId, Long actorEmployeeId, String reason) {
        requireReason(reason);
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        Employee actor = requireEmployee(actorEmployeeId);
        ReimbursementClaimStatus prev = claim.getStatus();

        claim.setStatus(ReimbursementClaimStatus.REJECTED);
        claimRepository.save(claim);
        invoiceIdentityService.releaseAllForClaim(claim.getId(), "Claim rejected by Bill Section: " + reason);

        recordAction(claim, MedicalClaimActionType.HR_REJECT, actor, prev, ReimbursementClaimStatus.REJECTED, reason);
        return toDetail(claim);
    }

    // ---- Helpers ----

    private List<MedicalClaimAdmissibilityLine> currentAdmissibilityLines(MedicalClaim claim) {
        Long submissionId = submissionRepository.findTopByClaim_IdOrderByVersionDesc(claim.getId())
                .orElseThrow(() -> new BusinessRuleViolationException("No frozen submission is available for claim " + claim.getId()))
                .getId();
        return admissibilityLineRepository.findBySubmissionLine_Submission_IdOrderByIdAsc(submissionId);
    }

    private MedicalPhysicalBillStatus parseDecision(String decision) {
        if (decision == null) {
            throw new BusinessRuleViolationException("decision is required and must be RECEIVED or NOT_RECEIVED");
        }
        try {
            MedicalPhysicalBillStatus parsed = MedicalPhysicalBillStatus.valueOf(decision.trim());
            if (parsed == MedicalPhysicalBillStatus.PENDING) {
                throw new IllegalArgumentException();
            }
            return parsed;
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleViolationException("decision must be RECEIVED or NOT_RECEIVED");
        }
    }

    private void requireActionable(MedicalClaim claim) {
        if (claim.getStatus() != ReimbursementClaimStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " is not eligible for Bill Section actions in status " + claim.getStatus());
        }
    }

    private void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("A reason is required for this action");
        }
    }

    private MedicalClaim requireClaim(Long id) {
        return claimRepository.findById(id).orElseThrow(() -> new BusinessRuleViolationException("Medical claim not found: " + id));
    }

    private MedicalClaim requireClaimForUpdate(Long id) {
        return claimRepository.findByIdForUpdate(id).orElseThrow(() -> new BusinessRuleViolationException("Medical claim not found: " + id));
    }

    private Employee requireEmployee(Long employeeId) {
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Could not resolve the authenticated HR actor");
        }
        return employeeRepository.findById(employeeId).orElseThrow(() -> new BusinessRuleViolationException("Employee not found: " + employeeId));
    }

    private void recordAction(MedicalClaim claim, MedicalClaimActionType type, Employee actor,
                               ReimbursementClaimStatus from, ReimbursementClaimStatus to, String reason) {
        actionRepository.save(new MedicalClaimAction(claim, type, actor, from, to, reason, null));
    }

    private MedicalClaimBillSectionDetailResponse toDetail(MedicalClaim claim) {
        List<MedicalClaimAdmissibilityLineResponse> lines = currentAdmissibilityLinesOrEmpty(claim).stream()
                .map(MedicalClaimAdmissibilityLineResponse::from).toList();
        List<MedicalClaimDocumentResponse> documents = documentRepository.findByClaim_IdOrderByUploadedAtAsc(claim.getId()).stream()
                .map(MedicalClaimDocumentResponse::from).toList();
        return MedicalClaimBillSectionDetailResponse.from(claim, lines, documents);
    }

    private List<MedicalClaimAdmissibilityLine> currentAdmissibilityLinesOrEmpty(MedicalClaim claim) {
        return submissionRepository.findTopByClaim_IdOrderByVersionDesc(claim.getId())
                .map(s -> admissibilityLineRepository.findBySubmissionLine_Submission_IdOrderByIdAsc(s.getId()))
                .orElse(List.of());
    }
}
