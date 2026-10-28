package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimAdmissibilityLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillSectionWorkspaceItem;
import in.gov.jci.hrms.dto.MedicalClaimFinanceDetailResponse;
import in.gov.jci.hrms.dto.MedicalClaimFinanceSanctionResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimAction;
import in.gov.jci.hrms.entity.MedicalClaimActionType;
import in.gov.jci.hrms.entity.MedicalClaimFinanceSanction;
import in.gov.jci.hrms.entity.MedicalClaimSubmission;
import in.gov.jci.hrms.entity.MedicalFinanceBillStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimActionRepository;
import in.gov.jci.hrms.repository.MedicalClaimAdmissibilityLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimFinanceSanctionRepository;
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
 * MED-6: Finance Examination, Sanction &amp; TDS. Mirrors {@code TravelClaimFinanceApprovalService}'s
 * maker/checker split; Finance may only reach a claim Bill Section has forwarded (status
 * VERIFIED_BY_HR). Sanction hands off to the EXISTING payment route unchanged (no new payment
 * table) - {@link in.gov.jci.hrms.service.ClaimsBillWorkspaceService#decideMedicalClaimChannel}
 * already reads {@code status == APPROVED_BY_FINANCE}; MED-7 adds the DF/MD gate on top of that
 * same read, not a parallel one.
 */
@Service
public class MedicalClaimFinanceService {

    private final MedicalClaimRepository claimRepository;
    private final MedicalClaimActionRepository actionRepository;
    private final MedicalClaimAdmissibilityLineRepository admissibilityLineRepository;
    private final MedicalClaimSubmissionRepository submissionRepository;
    private final MedicalClaimFinanceSanctionRepository sanctionRepository;
    private final EmployeeRepository employeeRepository;
    private final MedicalInvoiceIdentityService invoiceIdentityService;

    public MedicalClaimFinanceService(MedicalClaimRepository claimRepository, MedicalClaimActionRepository actionRepository,
                                       MedicalClaimAdmissibilityLineRepository admissibilityLineRepository,
                                       MedicalClaimSubmissionRepository submissionRepository,
                                       MedicalClaimFinanceSanctionRepository sanctionRepository, EmployeeRepository employeeRepository,
                                       MedicalInvoiceIdentityService invoiceIdentityService) {
        this.claimRepository = claimRepository;
        this.actionRepository = actionRepository;
        this.admissibilityLineRepository = admissibilityLineRepository;
        this.submissionRepository = submissionRepository;
        this.sanctionRepository = sanctionRepository;
        this.employeeRepository = employeeRepository;
        this.invoiceIdentityService = invoiceIdentityService;
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimBillSectionWorkspaceItem> listWorkspace() {
        return listWorkspace((root, query, cb) -> cb.conjunction());
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimBillSectionWorkspaceItem> listWorkspace(Specification<MedicalClaim> scope) {
        Specification<MedicalClaim> queue = (root, query, cb) -> cb.equal(root.get("status"), ReimbursementClaimStatus.VERIFIED_BY_HR);
        return claimRepository.findAll(scope.and(queue), Sort.by("createdAt").ascending()).stream()
                .map(MedicalClaimBillSectionWorkspaceItem::from).toList();
    }

    @Transactional(readOnly = true)
    public MedicalClaimFinanceDetailResponse getDetail(Long claimId) {
        return toDetail(requireClaim(claimId));
    }

    // ---- Maker: examination note ----

    @Transactional
    public MedicalClaimFinanceDetailResponse examine(Long claimId, Long actorEmployeeId, String note) {
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        Employee actor = requireEmployee(actorEmployeeId);

        if (claim.getFinanceBillStatus() == MedicalFinanceBillStatus.PENDING_EXAMINATION) {
            claim.setFinanceBillStatus(MedicalFinanceBillStatus.UNDER_EXAMINATION);
        }
        claim.setFinanceExaminationNote(note);
        claim.setFinanceBillStatusAt(Instant.now());
        claim.setFinanceBillStatusByEmployee(actor);
        claimRepository.save(claim);

        recordAction(claim, MedicalClaimActionType.FINANCE_EXAMINATION_NOTE, actor, claim.getStatus(), claim.getStatus(), note);
        return toDetail(claim);
    }

    // ---- Checker: return to Bill Section ----

    @Transactional
    public MedicalClaimFinanceDetailResponse returnToBillSection(Long claimId, Long actorEmployeeId, String reason) {
        requireReason(reason);
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        Employee actor = requireEmployee(actorEmployeeId);

        claim.setFinanceBillStatus(MedicalFinanceBillStatus.RETURNED_TO_BILL_SECTION);
        claim.setFinanceReturnReason(reason);
        claim.setFinanceBillStatusAt(Instant.now());
        claim.setFinanceBillStatusByEmployee(actor);
        claimRepository.save(claim);

        recordAction(claim, MedicalClaimActionType.FINANCE_RETURN_TO_BILL_SECTION, actor, claim.getStatus(), claim.getStatus(), reason);
        return toDetail(claim);
    }

    // ---- Checker: sanction ----

    /**
     * Gross/TDS/advance/net are kept separately visible; net is always computed, never
     * client-supplied, so it can never drift from gross - tds - advance. TDS itself is Finance's
     * own authorized figure - this method never computes or assumes a tax rate.
     *
     * <p>Also callable on an already-sanctioned (APPROVED_BY_FINANCE) claim - a same-version
     * correction (e.g. a TDS fix) with no Bill Section/employee involvement. Either way this
     * always creates a NEW {@code MedicalClaimFinanceSanction} row and resets MED-7's DF/MD gate,
     * since any re-sanction is a material revision regardless of whether the submission version changed.
     */
    @Transactional
    public MedicalClaimFinanceDetailResponse sanction(Long claimId, Long actorEmployeeId, BigDecimal grossSanctionedAmount,
                                                        BigDecimal tdsAmount, BigDecimal advanceAdjustmentAmount, String remarks) {
        MedicalClaim claim = requireClaimForUpdate(claimId);
        if (claim.getStatus() != ReimbursementClaimStatus.VERIFIED_BY_HR && claim.getStatus() != ReimbursementClaimStatus.APPROVED_BY_FINANCE) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " is not eligible for Finance sanction in status " + claim.getStatus());
        }
        if (grossSanctionedAmount == null || grossSanctionedAmount.signum() < 0) {
            throw new BusinessRuleViolationException("grossSanctionedAmount is required and cannot be negative");
        }
        if (claim.getTotalAllowedAmount() != null && grossSanctionedAmount.compareTo(claim.getTotalAllowedAmount()) > 0) {
            throw new BusinessRuleViolationException(
                    "grossSanctionedAmount cannot exceed the HR-allowed amount (" + claim.getTotalAllowedAmount() + ")");
        }
        BigDecimal tds = tdsAmount != null ? tdsAmount : BigDecimal.ZERO;
        BigDecimal advance = advanceAdjustmentAmount != null ? advanceAdjustmentAmount : BigDecimal.ZERO;
        if (tds.signum() < 0 || advance.signum() < 0) {
            throw new BusinessRuleViolationException("tdsAmount and advanceAdjustmentAmount cannot be negative");
        }
        BigDecimal net = grossSanctionedAmount.subtract(tds).subtract(advance);
        if (net.signum() < 0) {
            throw new BusinessRuleViolationException("TDS and advance adjustment cannot together exceed the gross sanctioned amount");
        }
        Employee actor = requireEmployee(actorEmployeeId);
        MedicalClaimSubmission submission = submissionRepository.findTopByClaim_IdOrderByVersionDesc(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("No frozen submission is available for claim " + claimId));
        ReimbursementClaimStatus prev = claim.getStatus();
        Instant now = Instant.now();

        sanctionRepository.save(new MedicalClaimFinanceSanction(claim, submission, actor, now, grossSanctionedAmount, tds, advance, net, remarks));

        claim.setApprovedByFinance(actor.getEmployeeCode());
        claim.setStatus(ReimbursementClaimStatus.APPROVED_BY_FINANCE);
        claim.setFinanceBillStatus(MedicalFinanceBillStatus.SANCTIONED);
        claim.setFinanceBillStatusAt(now);
        claim.setFinanceBillStatusByEmployee(actor);
        // MED-7: every (re)sanction is a material revision - any prior DF/MD gate no longer applies.
        claim.setPaymentReadyFromAuthorityGate(false);
        claim.setCutoffCycleYear(null);
        claim.setCutoffCycleMonth(null);
        claimRepository.save(claim);

        recordAction(claim, MedicalClaimActionType.FINANCE_SANCTION, actor, prev, ReimbursementClaimStatus.APPROVED_BY_FINANCE, remarks);
        return toDetail(claim);
    }

    // ---- Checker: reject ----

    @Transactional
    public MedicalClaimFinanceDetailResponse reject(Long claimId, Long actorEmployeeId, String reason) {
        requireReason(reason);
        MedicalClaim claim = requireClaimForUpdate(claimId);
        requireActionable(claim);
        Employee actor = requireEmployee(actorEmployeeId);
        ReimbursementClaimStatus prev = claim.getStatus();

        claim.setStatus(ReimbursementClaimStatus.REJECTED);
        claimRepository.save(claim);
        invoiceIdentityService.releaseAllForClaim(claim.getId(), "Claim rejected by Finance: " + reason);

        recordAction(claim, MedicalClaimActionType.FINANCE_REJECT, actor, prev, ReimbursementClaimStatus.REJECTED, reason);
        return toDetail(claim);
    }

    // ---- Helpers ----

    private void requireActionable(MedicalClaim claim) {
        if (claim.getStatus() != ReimbursementClaimStatus.VERIFIED_BY_HR) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " is not eligible for Finance actions in status " + claim.getStatus());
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
            throw new BusinessRuleViolationException("Could not resolve the authenticated Finance actor");
        }
        return employeeRepository.findById(employeeId).orElseThrow(() -> new BusinessRuleViolationException("Employee not found: " + employeeId));
    }

    private void recordAction(MedicalClaim claim, MedicalClaimActionType type, Employee actor,
                               ReimbursementClaimStatus from, ReimbursementClaimStatus to, String reason) {
        actionRepository.save(new MedicalClaimAction(claim, type, actor, from, to, reason, null));
    }

    private MedicalClaimFinanceDetailResponse toDetail(MedicalClaim claim) {
        List<MedicalClaimAdmissibilityLineResponse> lines = submissionRepository.findTopByClaim_IdOrderByVersionDesc(claim.getId())
                .map(s -> admissibilityLineRepository.findBySubmissionLine_Submission_IdOrderByIdAsc(s.getId()))
                .orElse(List.of()).stream().map(MedicalClaimAdmissibilityLineResponse::from).toList();
        MedicalClaimFinanceSanctionResponse latestSanction = sanctionRepository.findTopByClaim_IdOrderByIdDesc(claim.getId())
                .map(MedicalClaimFinanceSanctionResponse::from).orElse(null);
        return MedicalClaimFinanceDetailResponse.from(claim, lines, latestSanction);
    }
}
