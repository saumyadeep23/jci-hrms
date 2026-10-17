package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcApplicationResponse;
import in.gov.jci.hrms.dto.LtcWithdrawalRequest;
import in.gov.jci.hrms.dto.LtcWithdrawalResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcApplicationActionType;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.entity.LtcSanctionLedger;
import in.gov.jci.hrms.entity.LtcWithdrawal;
import in.gov.jci.hrms.entity.LtcWithdrawalStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import in.gov.jci.hrms.repository.LtcWithdrawalRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.ApplicationRole;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

/**
 * LTC-7 Withdrawal/Cancellation service.
 *
 * <p>Pre-sanction: employee can withdraw directly (no HR approval). RESERVED entitlement
 * is atomically released. Application moves to WITHDRAWN.
 *
 * <p>Post-sanction: employee requests withdrawal, which moves the application to
 * WITHDRAWAL_REQUESTED and requires HR_ADMIN approval. If HR_ADMIN is the applicant,
 * HR_ADMIN_PERS approves (same conflict-routing logic as sanction authority).
 *
 * <p>Entitlement restoration: only if TA/DA handoff is not ACKNOWLEDGED (no claims exist)
 * and the entitlement validity has not expired. Otherwise fails closed.
 *
 * <p>Sanction record is NEVER deleted or modified — it is the immutable history.
 */
@Service
public class LtcWithdrawalService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter REF_FMT = DateTimeFormatter.ofPattern("yyyy/MM");

    private static final Set<LtcApplicationStatus> PRE_SANCTION_WITHDRAWABLE = Set.of(
            LtcApplicationStatus.DRAFT,
            LtcApplicationStatus.SUBMITTED,
            LtcApplicationStatus.RETURNED,
            LtcApplicationStatus.UNDER_SCRUTINY,
            LtcApplicationStatus.RECOMMENDED
    );

    private final LtcApplicationRepository applicationRepository;
    private final LtcWithdrawalRepository withdrawalRepository;
    private final LtcEntitlementLedgerRepository entitlementRepository;
    private final LtcSanctionLedgerRepository sanctionRepository;
    private final LtcApplicationService applicationService;
    private final LtcHandoffService handoffService;
    private final EmployeeRepository employeeRepository;
    private final UserRoleAssignmentRepository assignmentRepository;
    private final RbacSecurity rbac;

    private Clock clock = Clock.system(IST);

    public LtcWithdrawalService(
            LtcApplicationRepository applicationRepository,
            LtcWithdrawalRepository withdrawalRepository,
            LtcEntitlementLedgerRepository entitlementRepository,
            LtcSanctionLedgerRepository sanctionRepository,
            LtcApplicationService applicationService,
            LtcHandoffService handoffService,
            EmployeeRepository employeeRepository,
            UserRoleAssignmentRepository assignmentRepository,
            RbacSecurity rbac) {
        this.applicationRepository = applicationRepository;
        this.withdrawalRepository = withdrawalRepository;
        this.entitlementRepository = entitlementRepository;
        this.sanctionRepository = sanctionRepository;
        this.applicationService = applicationService;
        this.handoffService = handoffService;
        this.employeeRepository = employeeRepository;
        this.assignmentRepository = assignmentRepository;
        this.rbac = rbac;
    }

    public void setClock(Clock clock) { this.clock = clock; }

    // ---- Employee self-service: request withdrawal --------------------------

    /**
     * Employee requests withdrawal of their own application.
     *
     * <p>Pre-sanction states (DRAFT, SUBMITTED, RETURNED, UNDER_SCRUTINY, RECOMMENDED):
     * immediately approved — entitlement released if RESERVED, application → WITHDRAWN.
     *
     * <p>SANCTIONED: creates a pending withdrawal request, application → WITHDRAWAL_REQUESTED.
     */
    @Transactional
    public LtcApplicationResponse requestWithdrawal(Long applicationId, String employeeCode,
                                                     LtcWithdrawalRequest req, Authentication auth) {
        if (!rbac.hasPermissionInScopeByEmployeeCode(auth, RbacPermission.LTC_APPLICATION_WITHDRAW, employeeCode)) {
            throw new BusinessRuleViolationException("Not authorized to withdraw LTC application");
        }
        if (req.reason() == null || req.reason().isBlank()) {
            throw new BusinessRuleViolationException("Withdrawal reason is required");
        }

        LtcApplication app = applicationRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + applicationId));

        // Verify applicant ownership
        if (!employeeCode.equals(app.getEmployeeCode())) {
            throw new BusinessRuleViolationException("Application " + applicationId + " does not belong to employee " + employeeCode);
        }

        Employee actor = requireEmployeeFromAuth(auth);
        LtcApplicationStatus currentStatus = app.getStatus();

        if (PRE_SANCTION_WITHDRAWABLE.contains(currentStatus)) {
            return executePreSanctionWithdrawal(app, actor, req.reason());
        }

        if (currentStatus == LtcApplicationStatus.SANCTIONED) {
            return requestPostSanctionWithdrawal(app, actor, req.reason());
        }

        if (currentStatus == LtcApplicationStatus.WITHDRAWAL_REQUESTED) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " already has a pending withdrawal request");
        }

        throw new BusinessRuleViolationException(
                "Cannot withdraw application in status " + currentStatus
                + ". Withdrawable states: DRAFT, SUBMITTED, RETURNED, UNDER_SCRUTINY, RECOMMENDED, SANCTIONED");
    }

    // ---- HR: approve post-sanction withdrawal --------------------------------

    /**
     * HR approves or rejects a post-sanction withdrawal request.
     *
     * <p>Approver must hold LTC_APPLICATION_WITHDRAW_APPROVE. Self-conflict routing:
     * if the applicant is HR_ADMIN, HR_ADMIN_PERS approves.
     * Otherwise HR_ADMIN approves.
     *
     * <p>On approval: checks downstream TA/DA state. If ACKNOWLEDGED, fails closed.
     * Otherwise: restores entitlement (CONSUMED → AVAILABLE) if validity permits,
     * marks application WITHDRAWN, and propagates cancellation to TA/DA handoff.
     *
     * <p>On rejection: withdrawal stays REJECTED, application returns to SANCTIONED.
     */
    @Transactional
    public LtcApplicationResponse reviewWithdrawal(Long applicationId, boolean approve,
                                                    String reviewRemarks, Authentication auth) {
        if (!rbac.hasPermission(auth, RbacPermission.LTC_APPLICATION_WITHDRAW_APPROVE)) {
            throw new BusinessRuleViolationException("Not authorized to review LTC withdrawal");
        }

        LtcApplication app = applicationRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + applicationId));

        if (app.getStatus() != LtcApplicationStatus.WITHDRAWAL_REQUESTED) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " must be in WITHDRAWAL_REQUESTED status (current: " + app.getStatus() + ")");
        }

        LtcWithdrawal withdrawal = withdrawalRepository
                .findByApplication_IdAndStatus(applicationId, LtcWithdrawalStatus.PENDING_APPROVAL)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No pending withdrawal request found for application " + applicationId));

        // Authority check: self-conflict routing same as sanction authority
        Long actorId = SecurityUtils.currentEmployeeId(auth);
        requireWithdrawalApprovalAuthority(app, actorId);

        Employee actor = requireEmployeeById(actorId);
        Instant now = Instant.now(clock);

        if (approve) {
            return executeWithdrawalApproval(app, withdrawal, actor, reviewRemarks, now);
        } else {
            return executeWithdrawalRejection(app, withdrawal, actor, reviewRemarks, now);
        }
    }

    // ---- HR: withdrawal queue ------------------------------------------------

    @Transactional(readOnly = true)
    public List<LtcWithdrawalResponse> getWithdrawalQueue() {
        return withdrawalRepository.findByStatusOrderByRequestedAtAsc(LtcWithdrawalStatus.PENDING_APPROVAL)
                .stream().map(LtcWithdrawalResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<LtcWithdrawalResponse> getWithdrawalsForApplication(Long applicationId) {
        applicationRepository.findById(applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + applicationId));
        return withdrawalRepository.findAll().stream()
                .filter(w -> w.getApplication().getId().equals(applicationId))
                .map(LtcWithdrawalResponse::from)
                .toList();
    }

    // ---- Internal: pre-sanction withdrawal ----------------------------------

    private LtcApplicationResponse executePreSanctionWithdrawal(
            LtcApplication app, Employee actor, String reason) {

        LtcApplicationStatus prev = app.getStatus();
        boolean entitlementReleased = false;

        // Release RESERVED entitlement if it was reserved
        if (prev != LtcApplicationStatus.DRAFT && prev != LtcApplicationStatus.RETURNED) {
            if (app.getEntitlement().getStatus() == LtcEntitlementStatus.RESERVED) {
                entitlementRepository.findByIdForUpdate(app.getEntitlement().getId()).ifPresent(e -> {
                    e.setStatus(LtcEntitlementStatus.AVAILABLE);
                    e.setReservedAt(null);
                    entitlementRepository.save(e);
                });
            }
        }

        app.setStatus(LtcApplicationStatus.WITHDRAWN);
        applicationRepository.save(app);

        // Record withdrawal (auto-approved for pre-sanction)
        LtcWithdrawal withdrawal = buildWithdrawalRecord(app, actor, reason, false, null);
        withdrawal.setStatus(LtcWithdrawalStatus.APPROVED);
        withdrawal.setReviewedAt(Instant.now(clock));
        withdrawal.setReviewedByEmployee(actor);
        withdrawal.setReviewedByEmployeeCode(actor.getEmployeeCode());
        withdrawal.setEntitlementRestored(prev != LtcApplicationStatus.DRAFT
                && prev != LtcApplicationStatus.RETURNED);
        withdrawalRepository.save(withdrawal);

        applicationService.recordAction(app, LtcApplicationActionType.WITHDRAW_REQUEST,
                actor.getId(), actor.getEmployeeCode(),
                prev, LtcApplicationStatus.WITHDRAWN, reason, null);

        return applicationService.toResponse(app);
    }

    // ---- Internal: post-sanction withdrawal request -------------------------

    private LtcApplicationResponse requestPostSanctionWithdrawal(
            LtcApplication app, Employee actor, String reason) {

        // Check no existing pending withdrawal
        if (withdrawalRepository.findByApplication_IdAndStatus(
                app.getId(), LtcWithdrawalStatus.PENDING_APPROVAL).isPresent()) {
            throw new BusinessRuleViolationException(
                    "Application " + app.getId() + " already has a pending withdrawal request");
        }

        LtcApplicationStatus prev = app.getStatus();
        LtcSanctionLedger sanction = sanctionRepository.findById(app.getSanctionId())
                .orElseThrow(() -> new BusinessRuleViolationException("Sanction record not found"));

        LtcWithdrawal withdrawal = buildWithdrawalRecord(app, actor, reason, true, sanction);
        withdrawalRepository.save(withdrawal);

        app.setStatus(LtcApplicationStatus.WITHDRAWAL_REQUESTED);
        applicationRepository.save(app);

        applicationService.recordAction(app, LtcApplicationActionType.WITHDRAW_REQUEST,
                actor.getId(), actor.getEmployeeCode(),
                prev, LtcApplicationStatus.WITHDRAWAL_REQUESTED, reason, null);

        return applicationService.toResponse(app);
    }

    // ---- Internal: approval --------------------------------------------------

    private LtcApplicationResponse executeWithdrawalApproval(
            LtcApplication app, LtcWithdrawal withdrawal,
            Employee actor, String reviewRemarks, Instant now) {

        // Fail-closed: check TA/DA acknowledgement (claims exist → unsafe reversal)
        if (handoffService.isTadaAcknowledged(app.getId())) {
            throw new BusinessRuleViolationException(
                    "Cannot approve withdrawal: TA/DA has acknowledged and created claims against sanction "
                    + app.getSanctionId() + ". Manual resolution required.");
        }

        LtcApplicationStatus prev = app.getStatus();
        boolean entitlementRestored = false;

        // Restore entitlement from CONSUMED to AVAILABLE if validity permits
        var entitlement = entitlementRepository.findByIdForUpdate(app.getEntitlement().getId())
                .orElseThrow(() -> new BusinessRuleViolationException("Entitlement not found"));

        LocalDate today = LocalDate.now(clock);
        if (entitlement.getStatus() == LtcEntitlementStatus.CONSUMED
                && !today.isAfter(entitlement.effectiveValidityEnd())) {
            entitlement.setStatus(LtcEntitlementStatus.AVAILABLE);
            entitlement.setConsumedAt(null);
            entitlement.setReservedAt(null);
            entitlementRepository.save(entitlement);
            entitlementRestored = true;
        } else if (entitlement.getStatus() == LtcEntitlementStatus.CONSUMED) {
            // Entitlement validity expired — note in withdrawal but do not block
            withdrawal.setDownstreamBlockReason(
                    "Entitlement validity expired on " + entitlement.effectiveValidityEnd()
                    + "; entitlement cannot be restored for re-use");
        }

        // Propagate cancellation to TA/DA handoff (best-effort; already checked not ACKNOWLEDGED)
        handoffService.requestCancellation(app.getId());

        // Complete the withdrawal
        withdrawal.setStatus(LtcWithdrawalStatus.APPROVED);
        withdrawal.setReviewedAt(now);
        withdrawal.setReviewedByEmployee(actor);
        withdrawal.setReviewedByEmployeeCode(actor.getEmployeeCode());
        withdrawal.setReviewRemarks(reviewRemarks);
        withdrawal.setEntitlementRestored(entitlementRestored);
        withdrawalRepository.save(withdrawal);

        app.setStatus(LtcApplicationStatus.WITHDRAWN);
        applicationRepository.save(app);

        applicationService.recordAction(app, LtcApplicationActionType.WITHDRAW_APPROVE,
                actor.getId(), actor.getEmployeeCode(),
                prev, LtcApplicationStatus.WITHDRAWN, reviewRemarks, null);

        return applicationService.toResponse(app);
    }

    // ---- Internal: rejection ------------------------------------------------

    private LtcApplicationResponse executeWithdrawalRejection(
            LtcApplication app, LtcWithdrawal withdrawal,
            Employee actor, String reviewRemarks, Instant now) {

        LtcApplicationStatus prev = app.getStatus();

        withdrawal.setStatus(LtcWithdrawalStatus.REJECTED);
        withdrawal.setReviewedAt(now);
        withdrawal.setReviewedByEmployee(actor);
        withdrawal.setReviewedByEmployeeCode(actor.getEmployeeCode());
        withdrawal.setReviewRemarks(reviewRemarks);
        withdrawalRepository.save(withdrawal);

        // Return to SANCTIONED
        app.setStatus(LtcApplicationStatus.SANCTIONED);
        applicationRepository.save(app);

        applicationService.recordAction(app, LtcApplicationActionType.WITHDRAW_REJECT,
                actor.getId(), actor.getEmployeeCode(),
                prev, LtcApplicationStatus.SANCTIONED, reviewRemarks, null);

        return applicationService.toResponse(app);
    }

    // ---- Authority enforcement ----------------------------------------------

    /**
     * Withdrawal approval authority mirrors sanction authority:
     * NORMAL / CONFLICT_HR_ADMIN_PERS → HR_ADMIN approves.
     * CONFLICT_HR_ADMIN → HR_ADMIN_PERS approves.
     */
    private void requireWithdrawalApprovalAuthority(LtcApplication app, Long actorId) {
        String requiredRole = "CONFLICT_HR_ADMIN".equals(app.getScrutinyRoute())
                ? ApplicationRole.HR_ADMIN_PERS
                : ApplicationRole.HR_ADMIN;
        if (assignmentRepository.findActiveAssignmentsByEmployeeAndRole(actorId, requiredRole).isEmpty()) {
            throw new BusinessRuleViolationException(
                    "Withdrawal approval requires role " + requiredRole
                    + " (routing: " + app.getScrutinyRoute() + ")");
        }
        // Self-conflict check: the approver must not be the applicant if HR_ADMIN is the approver
        // (this is handled structurally by the conflict routing, which excludes the applicant from the approver role)
    }

    // ---- Helpers ------------------------------------------------------------

    private LtcWithdrawal buildWithdrawalRecord(LtcApplication app, Employee actor,
                                                  String reason, boolean postSanction,
                                                  LtcSanctionLedger sanction) {
        LtcWithdrawal w = new LtcWithdrawal();
        w.setApplication(app);
        w.setEmployeeCode(app.getEmployeeCode());
        w.setSanction(sanction);
        w.setPostSanction(postSanction);
        w.setWithdrawalReason(reason);
        w.setRequestedByEmployee(actor);
        w.setRequestedByEmployeeCode(actor.getEmployeeCode());
        w.setStatus(LtcWithdrawalStatus.PENDING_APPROVAL);

        // Generate withdrawal ref: LTC-WD/YYYY/MM/NNNNNN
        long seq = withdrawalRepository.nextWithdrawalRefSeq();
        String ref = "LTC-WD/" + LocalDate.now(clock).format(REF_FMT) + "/" + String.format("%06d", seq);
        w.setWithdrawalRef(ref);
        return w;
    }

    private Employee requireEmployeeFromAuth(Authentication auth) {
        Long employeeId = SecurityUtils.currentEmployeeId(auth);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authentication must carry employee_id claim");
        }
        return requireEmployeeById(employeeId);
    }

    private Employee requireEmployeeById(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("Actor employee not found: " + id));
    }
}
