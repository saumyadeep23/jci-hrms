package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimAuthorityDecisionResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimAction;
import in.gov.jci.hrms.entity.MedicalClaimActionType;
import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecision;
import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecisionType;
import in.gov.jci.hrms.entity.MedicalClaimFinanceSanction;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimActionRepository;
import in.gov.jci.hrms.repository.MedicalClaimAuthorityDecisionRepository;
import in.gov.jci.hrms.repository.MedicalClaimFinanceSanctionRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * MED-7: Mandatory Director Finance Concurrence + Managing Director Approval. Authority is
 * resolved via the EXISTING POST-08 {@link PostAuthorityResolver} - never a flat RBAC role. The
 * ONLY authorization check for either decision is "does the caller's own employee id match the
 * post holder {@link PostAuthorityResolver} currently resolves" - no permission is ever granted
 * to any role for these two actions (see the controller: it gates on {@code isAuthenticated()}
 * only), per MEDICAL_WORKFLOW_REQUIREMENTS.md: "Do not equate a general Finance role with
 * Director Finance concurrence or Managing Director approval."
 *
 * <p>MD approval cannot be recorded before a DF concurrence exists for the SAME sanction. Both
 * are tied to the exact {@link MedicalClaimFinanceSanction}, not the claim or submission version,
 * so any later material revision (MED-3's resubmit, MED-6's re-sanction) naturally invalidates
 * them - old decisions remain in history, never overwritten.
 */
@Service
public class MedicalClaimAuthorityGateService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final MedicalClaimRepository claimRepository;
    private final MedicalClaimFinanceSanctionRepository sanctionRepository;
    private final MedicalClaimAuthorityDecisionRepository decisionRepository;
    private final MedicalClaimActionRepository actionRepository;
    private final EmployeeRepository employeeRepository;
    private final DepartmentRepository departmentRepository;
    private final PostAuthorityResolver postAuthorityResolver;
    private final String financeDepartmentCode;

    public MedicalClaimAuthorityGateService(MedicalClaimRepository claimRepository,
                                             MedicalClaimFinanceSanctionRepository sanctionRepository,
                                             MedicalClaimAuthorityDecisionRepository decisionRepository,
                                             MedicalClaimActionRepository actionRepository,
                                             EmployeeRepository employeeRepository,
                                             DepartmentRepository departmentRepository,
                                             PostAuthorityResolver postAuthorityResolver,
                                             @Value("${hrms.medical.finance-department-code:}") String financeDepartmentCode) {
        this.claimRepository = claimRepository;
        this.sanctionRepository = sanctionRepository;
        this.decisionRepository = decisionRepository;
        this.actionRepository = actionRepository;
        this.employeeRepository = employeeRepository;
        this.departmentRepository = departmentRepository;
        this.postAuthorityResolver = postAuthorityResolver;
        this.financeDepartmentCode = (financeDepartmentCode == null || financeDepartmentCode.isBlank())
                ? null : financeDepartmentCode.trim();
    }

    @Transactional
    public MedicalClaimAuthorityDecisionResponse directorFinanceDecision(Long claimId, Long actorEmployeeId, boolean concur, String remarks) {
        if (financeDepartmentCode == null) {
            throw new BusinessRuleViolationException(
                    "Director Finance concurrence is not available - hrms.medical.finance-department-code is not configured");
        }
        Long financeDepartmentId = departmentRepository.findByCode(financeDepartmentCode)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Configured Finance department code '" + financeDepartmentCode + "' does not exist"))
                .getId();
        MedicalClaim claim = requireClaimForUpdate(claimId);
        MedicalClaimFinanceSanction sanction = requireLatestSanction(claim);
        requireNoExistingDecision(sanction.getId(), List.of(MedicalClaimAuthorityDecisionType.DF_CONCURRENCE, MedicalClaimAuthorityDecisionType.DF_NON_CONCURRENCE), "Director Finance");

        PostAuthorityResolver.Resolution resolution = postAuthorityResolver.resolve(
                PostAuthorityType.DIRECTOR, PostAuthorityResolver.ScopeKey.department(financeDepartmentId), LocalDate.now(IST));
        Employee actor = requireAuthorizedActor(resolution, actorEmployeeId, "Director Finance");

        MedicalClaimAuthorityDecisionType type = concur ? MedicalClaimAuthorityDecisionType.DF_CONCURRENCE : MedicalClaimAuthorityDecisionType.DF_NON_CONCURRENCE;
        Instant now = Instant.now();
        MedicalClaimAuthorityDecision decision = decisionRepository.save(new MedicalClaimAuthorityDecision(
                sanction, type, PostAuthorityType.DIRECTOR, actor, remarks, now, null, null));

        recordAction(claim, concur ? MedicalClaimActionType.DF_CONCURRENCE : MedicalClaimActionType.DF_NON_CONCURRENCE, actor, remarks);
        return MedicalClaimAuthorityDecisionResponse.from(decision);
    }

    @Transactional
    public MedicalClaimAuthorityDecisionResponse managingDirectorDecision(Long claimId, Long actorEmployeeId, boolean approve, String remarks) {
        MedicalClaim claim = requireClaimForUpdate(claimId);
        MedicalClaimFinanceSanction sanction = requireLatestSanction(claim);
        requireNoExistingDecision(sanction.getId(), List.of(MedicalClaimAuthorityDecisionType.MD_APPROVAL, MedicalClaimAuthorityDecisionType.MD_NON_APPROVAL), "Managing Director");

        Optional<MedicalClaimAuthorityDecision> dfConcurrence = decisionRepository
                .findBySanction_IdAndDecisionTypeIn(sanction.getId(), List.of(MedicalClaimAuthorityDecisionType.DF_CONCURRENCE));
        if (dfConcurrence.isEmpty()) {
            throw new BusinessRuleViolationException(
                    "Managing Director approval cannot be recorded before Director Finance concurrence for this sanctioned bill version");
        }

        PostAuthorityResolver.Resolution resolution = postAuthorityResolver.resolve(
                PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityResolver.ScopeKey.NONE, LocalDate.now(IST));
        Employee actor = requireAuthorizedActor(resolution, actorEmployeeId, "Managing Director");

        MedicalClaimAuthorityDecisionType type = approve ? MedicalClaimAuthorityDecisionType.MD_APPROVAL : MedicalClaimAuthorityDecisionType.MD_NON_APPROVAL;
        Instant now = Instant.now();
        Integer cutoffYear = null;
        Integer cutoffMonth = null;
        if (approve) {
            PayrollAttendancePeriod cycle = PayrollAttendancePeriod.containing(LocalDate.now(IST));
            cutoffYear = cycle.cycleYear();
            cutoffMonth = cycle.cycleMonth();
        }
        MedicalClaimAuthorityDecision decision = decisionRepository.save(new MedicalClaimAuthorityDecision(
                sanction, type, PostAuthorityType.HEAD_OF_ORGANISATION, actor, remarks, now, cutoffYear, cutoffMonth));

        if (approve) {
            claim.setPaymentReadyFromAuthorityGate(true);
            claim.setCutoffCycleYear(cutoffYear);
            claim.setCutoffCycleMonth(cutoffMonth);
            claimRepository.save(claim);
        }

        recordAction(claim, approve ? MedicalClaimActionType.MD_APPROVAL : MedicalClaimActionType.MD_NON_APPROVAL, actor, remarks);
        return MedicalClaimAuthorityDecisionResponse.from(decision);
    }

    /** MED-10: the dashboard-only identity check, reusing the same resolution as the decision actions - throws unless the caller IS the currently resolved Director Finance. */
    @Transactional(readOnly = true)
    public void requireCurrentDirectorFinance(Long actorEmployeeId) {
        if (financeDepartmentCode == null) {
            throw new BusinessRuleViolationException("hrms.medical.finance-department-code is not configured");
        }
        Long financeDepartmentId = departmentRepository.findByCode(financeDepartmentCode)
                .orElseThrow(() -> new BusinessRuleViolationException("Configured Finance department code does not exist"))
                .getId();
        requireAuthorizedActor(postAuthorityResolver.resolve(PostAuthorityType.DIRECTOR,
                PostAuthorityResolver.ScopeKey.department(financeDepartmentId), LocalDate.now(IST)), actorEmployeeId, "Director Finance");
    }

    /** MED-10: same as {@link #requireCurrentDirectorFinance} for the Managing Director. */
    @Transactional(readOnly = true)
    public void requireCurrentManagingDirector(Long actorEmployeeId) {
        requireAuthorizedActor(postAuthorityResolver.resolve(PostAuthorityType.HEAD_OF_ORGANISATION,
                PostAuthorityResolver.ScopeKey.NONE, LocalDate.now(IST)), actorEmployeeId, "Managing Director");
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimAuthorityDecisionResponse> history(Long claimId) {
        MedicalClaim claim = requireClaim(claimId);
        return sanctionRepository.findByClaim_IdOrderByIdDesc(claim.getId()).stream()
                .flatMap(s -> decisionRepository.findBySanction_IdOrderByIdAsc(s.getId()).stream())
                .map(MedicalClaimAuthorityDecisionResponse::from)
                .toList();
    }

    // ---- Helpers ----

    private MedicalClaimFinanceSanction requireLatestSanction(MedicalClaim claim) {
        if (claim.getStatus() != ReimbursementClaimStatus.APPROVED_BY_FINANCE) {
            throw new BusinessRuleViolationException(
                    "Claim " + claim.getId() + " has no active Finance sanction to decide on (status " + claim.getStatus() + ")");
        }
        return sanctionRepository.findTopByClaim_IdOrderByIdDesc(claim.getId())
                .orElseThrow(() -> new BusinessRuleViolationException("No Finance sanction is available for claim " + claim.getId()));
    }

    private void requireNoExistingDecision(Long sanctionId, List<MedicalClaimAuthorityDecisionType> family, String authorityLabel) {
        if (decisionRepository.findBySanction_IdAndDecisionTypeIn(sanctionId, family).isPresent()) {
            throw new BusinessRuleViolationException(
                    authorityLabel + " has already decided on this sanctioned bill version - a material revision requires a new sanction");
        }
    }

    private Employee requireAuthorizedActor(PostAuthorityResolver.Resolution resolution, Long actorEmployeeId, String authorityLabel) {
        if (!resolution.isResolved()) {
            throw new BusinessRuleViolationException(
                    authorityLabel + " authority could not be resolved (" + resolution.reasonCode() + "): " + resolution.message());
        }
        if (actorEmployeeId == null || !resolution.holder().getId().equals(actorEmployeeId)) {
            throw new BusinessRuleViolationException(
                    "Only the currently resolved " + authorityLabel + " (" + resolution.holder().getEmployeeCode()
                            + ") may record this decision");
        }
        return employeeRepository.findById(actorEmployeeId)
                .orElseThrow(() -> new BusinessRuleViolationException("Employee not found: " + actorEmployeeId));
    }

    private MedicalClaim requireClaim(Long id) {
        return claimRepository.findById(id).orElseThrow(() -> new BusinessRuleViolationException("Medical claim not found: " + id));
    }

    private MedicalClaim requireClaimForUpdate(Long id) {
        return claimRepository.findByIdForUpdate(id).orElseThrow(() -> new BusinessRuleViolationException("Medical claim not found: " + id));
    }

    private void recordAction(MedicalClaim claim, MedicalClaimActionType type, Employee actor, String reason) {
        actionRepository.save(new MedicalClaimAction(claim, type, actor, claim.getStatus(), claim.getStatus(), reason, null));
    }
}
