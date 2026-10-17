package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcActionHistoryEntry;
import in.gov.jci.hrms.dto.LtcApplicationResponse;
import in.gov.jci.hrms.dto.LtcIntegrationContext;
import in.gov.jci.hrms.dto.LtcJourneyLegResponse;
import in.gov.jci.hrms.dto.LtcSanctionCommand;
import in.gov.jci.hrms.dto.LtcSanctionResponse;
import in.gov.jci.hrms.dto.LtcTadaEntitlement;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcApplicationAction;
import in.gov.jci.hrms.entity.LtcApplicationActionType;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.entity.LtcSanctionLedger;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcApplicationActionRepository;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcJourneyLegRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.ApplicationRole;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * LTC-5 HR Scrutiny Workbench service.
 *
 * <p>All state transitions enforce authority routing computed at submission time:
 * <ul>
 *   <li>NORMAL: HR_ADMIN_PERS scrutinizes/recommends; HR_ADMIN sanctions/rejects</li>
 *   <li>CONFLICT_HR_ADMIN_PERS: HR_MAKER_PERS scrutinizes/recommends; HR_ADMIN sanctions/rejects</li>
 *   <li>CONFLICT_HR_ADMIN: HR_MAKER_PERS scrutinizes/recommends; HR_ADMIN_PERS sanctions/rejects</li>
 * </ul>
 *
 * <p>Before sanction, revalidates: LTC-1 eligibility, LTC-2/6 entitlement (RESERVED+valid),
 * LTC-4 integration (PIMS, ALMS must be APPROVED, TA/DA state surfaced). Then calls
 * LTC-6 sanctionAndConsume() — no separate sanction mechanism created here.
 */
@Service
public class LtcWorkflowService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final LtcApplicationRepository applicationRepository;
    private final LtcApplicationActionRepository actionRepository;
    private final LtcApplicationService applicationService;
    private final LtcEntitlementService entitlementService;
    private final LtcSanctionService sanctionService;
    private final LtcSanctionLedgerRepository sanctionLedgerRepository;
    private final LtcIntegrationService integrationService;
    private final LtcHandoffService handoffService;
    private final EmployeeRepository employeeRepository;
    private final UserRoleAssignmentRepository assignmentRepository;
    private final RbacSecurity rbac;
    private final ObjectMapper objectMapper;
    private final LtcJourneyLegRepository journeyLegRepository;
    private final LtcJourneyLegService journeyLegService;

    private Clock clock = Clock.system(IST);

    public LtcWorkflowService(
            LtcApplicationRepository applicationRepository,
            LtcApplicationActionRepository actionRepository,
            LtcApplicationService applicationService,
            LtcEntitlementService entitlementService,
            LtcSanctionService sanctionService,
            LtcSanctionLedgerRepository sanctionLedgerRepository,
            LtcIntegrationService integrationService,
            LtcHandoffService handoffService,
            EmployeeRepository employeeRepository,
            UserRoleAssignmentRepository assignmentRepository,
            RbacSecurity rbac,
            ObjectMapper objectMapper,
            LtcJourneyLegRepository journeyLegRepository,
            LtcJourneyLegService journeyLegService) {
        this.applicationRepository = applicationRepository;
        this.actionRepository = actionRepository;
        this.applicationService = applicationService;
        this.entitlementService = entitlementService;
        this.sanctionService = sanctionService;
        this.sanctionLedgerRepository = sanctionLedgerRepository;
        this.integrationService = integrationService;
        this.handoffService = handoffService;
        this.employeeRepository = employeeRepository;
        this.assignmentRepository = assignmentRepository;
        this.rbac = rbac;
        this.objectMapper = objectMapper;
        this.journeyLegRepository = journeyLegRepository;
        this.journeyLegService = journeyLegService;
    }

    public void setClock(Clock clock) { this.clock = clock; }

    // ---- Read ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public LtcApplicationResponse getApplication(Long applicationId) {
        return applicationService.toResponse(requireApplication(applicationId));
    }

    @Transactional(readOnly = true)
    public List<LtcApplicationResponse> getWorkbenchQueue() {
        return applicationRepository.findByStatusInOrderBySubmittedAtAsc(List.of(
                        LtcApplicationStatus.SUBMITTED,
                        LtcApplicationStatus.UNDER_SCRUTINY,
                        LtcApplicationStatus.RECOMMENDED))
                .stream().map(applicationService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<LtcActionHistoryEntry> getApplicationHistory(Long applicationId) {
        requireApplication(applicationId); // 404 guard
        return actionRepository.findByApplication_IdOrderByActedAtAsc(applicationId)
                .stream().map(this::toHistoryEntry).toList();
    }

    // ---- Workflow actions ---------------------------------------------------

    /**
     * HR officer takes up scrutiny (SUBMITTED → UNDER_SCRUTINY).
     */
    @Transactional
    public LtcApplicationResponse takeUpScrutiny(Long applicationId, Authentication auth) {
        LtcApplication app = requireApplicationForUpdate(applicationId);
        requireScrutinyAuthority(app, auth);

        if (app.getStatus() != LtcApplicationStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " must be SUBMITTED for scrutiny (current: " + app.getStatus() + ")");
        }

        Employee actor = requireEmployeeFromAuth(auth);
        LtcApplicationStatus prev = app.getStatus();
        app.setStatus(LtcApplicationStatus.UNDER_SCRUTINY);
        app.setScrutinyOfficer(actor);
        applicationRepository.save(app);

        recordAction(app, LtcApplicationActionType.TAKE_UP_SCRUTINY,
                actor.getId(), actor.getEmployeeCode(), prev, LtcApplicationStatus.UNDER_SCRUTINY, null, null);
        return applicationService.toResponse(app);
    }

    /**
     * HR officer returns application with reason (UNDER_SCRUTINY → RETURNED).
     * Releases the reserved entitlement back to AVAILABLE.
     */
    @Transactional
    public LtcApplicationResponse returnApplication(Long applicationId, String reason, Authentication auth) {
        LtcApplication app = requireApplicationForUpdate(applicationId);
        requireScrutinyAuthority(app, auth);

        if (app.getStatus() != LtcApplicationStatus.UNDER_SCRUTINY) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " must be UNDER_SCRUTINY to return (current: " + app.getStatus() + ")");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("Return reason is required");
        }

        Employee actor = requireEmployeeFromAuth(auth);
        LtcApplicationStatus prev = app.getStatus();

        // Release entitlement back to AVAILABLE
        entitlementService.release(app.getEntitlement().getId());

        app.setStatus(LtcApplicationStatus.RETURNED);
        app.setScrutinyOfficer(null);
        applicationRepository.save(app);

        recordAction(app, LtcApplicationActionType.RETURN,
                actor.getId(), actor.getEmployeeCode(), prev, LtcApplicationStatus.RETURNED, reason, null);
        return applicationService.toResponse(app);
    }

    /**
     * HR officer recommends the application (UNDER_SCRUTINY → RECOMMENDED).
     */
    @Transactional
    public LtcApplicationResponse recommendApplication(Long applicationId, String remarks, Authentication auth) {
        LtcApplication app = requireApplicationForUpdate(applicationId);
        requireScrutinyAuthority(app, auth);

        if (app.getStatus() != LtcApplicationStatus.UNDER_SCRUTINY) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " must be UNDER_SCRUTINY to recommend (current: " + app.getStatus() + ")");
        }

        Employee actor = requireEmployeeFromAuth(auth);
        LtcApplicationStatus prev = app.getStatus();
        app.setStatus(LtcApplicationStatus.RECOMMENDED);
        applicationRepository.save(app);

        recordAction(app, LtcApplicationActionType.RECOMMEND,
                actor.getId(), actor.getEmployeeCode(), prev, LtcApplicationStatus.RECOMMENDED, remarks, null);
        return applicationService.toResponse(app);
    }

    /**
     * HR officer sanctions the application (RECOMMENDED → SANCTIONED).
     *
     * <p>Pre-sanction revalidation:
     * <ol>
     *   <li>Entitlement must be RESERVED and within validity</li>
     *   <li>LTC-4: ALMS leave (if linked) must be APPROVED</li>
     *   <li>LTC-4: TA/DA state surfaced (NOT_CONFIGURED blocks sanction as fail-closed)</li>
     *   <li>LTC-1: re-validate eligibility via sanctionAndConsume</li>
     * </ol>
     * Then calls LTC-6 sanctionAndConsume() — no separate sanction record created here.
     */
    @Transactional
    public LtcApplicationResponse sanctionApplication(Long applicationId, String remarks, Authentication auth) {
        LtcApplication app = requireApplicationForUpdate(applicationId);
        requireSanctionAuthority(app, auth);

        if (app.getStatus() != LtcApplicationStatus.RECOMMENDED) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " must be RECOMMENDED for sanction (current: " + app.getStatus() + ")");
        }

        Employee actor = requireEmployeeFromAuth(auth);
        LocalDate today = LocalDate.now(clock);

        // Pre-sanction revalidation: LTC-4 integration (with journey mode/category/date)
        LocalDate journeyBusinessDate = app.getJourneyBusinessDate() != null
                ? app.getJourneyBusinessDate() : today;
        LtcIntegrationContext ctx = integrationService.resolveFullContext(
                app.getEmployee().getId(), app.getAlmsLeaveApplicationId(),
                app.getJourneyMode(), app.getTravelCategory(), journeyBusinessDate);

        // ALMS leave: if linked, must be APPROVED (SANCTIONED) for sanction
        if (app.getAlmsLeaveApplicationId() != null) {
            integrationService.revalidateLeaveForSanction(
                    app.getEmployee().getId(), app.getAlmsLeaveApplicationId());
        }

        // Multi-modal journeys (§2/§3): every leg is re-resolved and must independently resolve.
        // journeyMode/travelCategory on the application are a derived "MULTI_MODAL" summary in
        // this case and are never used for a single whole-application TA/DA check.
        List<LtcJourneyLegResponse> revalidatedLegs = journeyLegRepository
                .findByApplication_IdOrderBySequenceNoAsc(app.getId()).isEmpty()
                ? List.of() : journeyLegService.revalidateAllLegsForSanction(app.getId());
        boolean hasLegs = !revalidatedLegs.isEmpty();

        // TA/DA fail-closed: validate the selected journey mode/category against the entitlement.
        // NON_ADMISSIBLE, UNRESOLVED and NOT_CONFIGURED all block sanction. Skipped for a
        // multi-modal application — each leg was already independently revalidated above.
        LtcTadaEntitlement tada = ctx.tadaEntitlement();
        if (!hasLegs && !tada.resolvable()) {
            throw new BusinessRuleViolationException(
                    "TA/DA journey entitlement is " + tada.configurationState()
                    + " — sanction blocked. " + tada.derivedFrom());
        }

        // Snapshot integration context + immutable TA/DA journey evidence
        String integrationSnapshot = buildIntegrationSnapshot(ctx);
        app.setSanctionIntegrationSnapshot(integrationSnapshot);

        LtcApplicationStatus prev = app.getStatus();
        String sanctionIdempotencyKey = "LTC-SANCTION-APP-" + app.getId() + "-V" + app.getVersion();

        // Build sanction command for LTC-6 (entitlement is already RESERVED)
        LtcSanctionCommand command = new LtcSanctionCommand(
                app.getEntitlement().getId(),
                sanctionIdempotencyKey,
                app.getJourneyFrom(), app.getJourneyTo(),
                app.getJourneyStartDate(), app.getJourneyEndDate(),
                parseTravellerCount(app.getTravellersSnapshot()),
                app.getAlmsLeaveApplicationId() != null && ctx.leaveValidation() != null
                        ? ctx.leaveValidation().leaveTypeCode() : null,
                null, // alms_leave_days: not tracked at this stage
                hasLegs ? "MULTI_MODAL (" + revalidatedLegs.size() + " legs)" : ctx.tadaEntitlement().trainClass(),
                null, // da_entitlement_days: TA/DA module not wired yet
                null, // recommending_authority_id
                app.getScrutinyOfficer() != null ? app.getScrutinyOfficer().getEmployeeCode() : null,
                actor.getId(),
                actor.getEmployeeCode()
        );

        // Delegate to LTC-6 sanctionAndConsume (does LTC-1 re-check + entitlement CONSUMED)
        LtcSanctionResponse sanction = sanctionService.sanctionAndConsume(command);

        app.setSanctionId(sanction.id());
        app.setStatus(LtcApplicationStatus.SANCTIONED);
        applicationRepository.save(app);

        // LTC-8: create Service Book and TA/DA handoffs (idempotent, same transaction)
        LtcSanctionLedger sanctionLedger = sanctionLedgerRepository.findById(sanction.id())
                .orElseThrow(() -> new BusinessRuleViolationException("Sanction ledger not found: " + sanction.id()));

        // Persist immutable TA/DA journey evidence snapshot (per-leg when multi-modal)
        String journeySnapshot = hasLegs
                ? buildJourneyLegsSnapshot(revalidatedLegs, journeyBusinessDate)
                : buildTadaJourneySnapshot(tada, journeyBusinessDate);
        if (journeySnapshot == null) {
            throw new BusinessRuleViolationException(
                    "Failed to serialize TA/DA journey evidence — sanction cannot proceed without snapshot");
        }
        sanctionLedger.setTadaJourneySnapshot(journeySnapshot);
        sanctionLedgerRepository.save(sanctionLedger);

        handoffService.createHandoffs(app, sanctionLedger);

        String supData = buildSupplementaryData(sanction, ctx);
        recordAction(app, LtcApplicationActionType.SANCTION,
                actor.getId(), actor.getEmployeeCode(), prev, LtcApplicationStatus.SANCTIONED, remarks, supData);
        return applicationService.toResponse(app);
    }

    /**
     * HR officer rejects the application (RECOMMENDED → REJECTED).
     * Releases the reserved entitlement back to AVAILABLE.
     */
    @Transactional
    public LtcApplicationResponse rejectApplication(Long applicationId, String reason, Authentication auth) {
        LtcApplication app = requireApplicationForUpdate(applicationId);
        requireSanctionAuthority(app, auth);

        if (app.getStatus() != LtcApplicationStatus.RECOMMENDED) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " must be RECOMMENDED for rejection (current: " + app.getStatus() + ")");
        }

        Employee actor = requireEmployeeFromAuth(auth);
        LtcApplicationStatus prev = app.getStatus();

        // Release entitlement back to AVAILABLE
        entitlementService.release(app.getEntitlement().getId());

        app.setStatus(LtcApplicationStatus.REJECTED);
        applicationRepository.save(app);

        recordAction(app, LtcApplicationActionType.REJECT,
                actor.getId(), actor.getEmployeeCode(), prev, LtcApplicationStatus.REJECTED, reason, null);
        return applicationService.toResponse(app);
    }

    // ---- Authority enforcement ----------------------------------------------

    /**
     * Checks that the caller holds scrutiny authority for this application's routing.
     * Routing:
     * <ul>
     *   <li>NORMAL → HR_ADMIN_PERS</li>
     *   <li>CONFLICT_HR_ADMIN_PERS → HR_MAKER_PERS</li>
     *   <li>CONFLICT_HR_ADMIN → HR_MAKER_PERS</li>
     * </ul>
     */
    private void requireScrutinyAuthority(LtcApplication app, Authentication auth) {
        if (app.getEmployee().getId().equals(SecurityUtils.currentEmployeeId(auth))) {
            throw new BusinessRuleViolationException("Applicant cannot scrutinize their own application");
        }
        if (!rbac.hasPermission(auth, RbacPermission.LTC_APPLICATION_SCRUTINIZE)) {
            throw new BusinessRuleViolationException("Not authorized for LTC scrutiny");
        }
        Long actorId = SecurityUtils.currentEmployeeId(auth);
        String requiredRole = "NORMAL".equals(app.getScrutinyRoute())
                ? ApplicationRole.HR_ADMIN_PERS
                : ApplicationRole.HR_MAKER_PERS;
        if (assignmentRepository.findActiveAssignmentsByEmployeeAndRole(actorId, requiredRole).isEmpty()) {
            throw new BusinessRuleViolationException(
                    "Scrutiny of this application requires role " + requiredRole
                    + " (routing: " + app.getScrutinyRoute() + ")");
        }
    }

    /**
     * Checks that the caller holds sanction authority for this application's routing.
     * Routing:
     * <ul>
     *   <li>NORMAL → HR_ADMIN</li>
     *   <li>CONFLICT_HR_ADMIN_PERS → HR_ADMIN</li>
     *   <li>CONFLICT_HR_ADMIN → HR_ADMIN_PERS</li>
     * </ul>
     */
    private void requireSanctionAuthority(LtcApplication app, Authentication auth) {
        if (app.getEmployee().getId().equals(SecurityUtils.currentEmployeeId(auth))) {
            throw new BusinessRuleViolationException("Applicant cannot sanction their own application");
        }
        if (!rbac.hasPermission(auth, RbacPermission.LTC_APPLICATION_SANCTION)) {
            throw new BusinessRuleViolationException("Not authorized for LTC sanction");
        }
        Long actorId = SecurityUtils.currentEmployeeId(auth);
        String requiredRole = "CONFLICT_HR_ADMIN".equals(app.getScrutinyRoute())
                ? ApplicationRole.HR_ADMIN_PERS
                : ApplicationRole.HR_ADMIN;
        if (assignmentRepository.findActiveAssignmentsByEmployeeAndRole(actorId, requiredRole).isEmpty()) {
            throw new BusinessRuleViolationException(
                    "Sanction of this application requires role " + requiredRole
                    + " (routing: " + app.getScrutinyRoute() + ")");
        }
    }

    // ---- Helpers ------------------------------------------------------------

    private LtcApplication requireApplication(Long id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + id));
    }

    private LtcApplication requireApplicationForUpdate(Long id) {
        return applicationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + id));
    }

    private Employee requireEmployeeFromAuth(Authentication auth) {
        Long employeeId = SecurityUtils.currentEmployeeId(auth);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authentication must carry employee_id claim");
        }
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessRuleViolationException("Actor employee not found: " + employeeId));
    }

    private void recordAction(LtcApplication app, LtcApplicationActionType actionType,
                               Long actorId, String actorCode,
                               LtcApplicationStatus from, LtcApplicationStatus to,
                               String reason, String supplementaryData) {
        applicationService.recordAction(app, actionType, actorId, actorCode, from, to, reason, supplementaryData);
    }

    private LtcActionHistoryEntry toHistoryEntry(LtcApplicationAction a) {
        return new LtcActionHistoryEntry(
                a.getId(), a.getActionType().name(),
                a.getActorEmployeeId(), a.getActorEmployeeCode(),
                a.getFromStatus().name(), a.getToStatus().name(),
                a.getActionReason(), a.getSupplementaryData(), a.getActedAt());
    }

    private Integer parseTravellerCount(String snapshot) {
        if (snapshot == null || snapshot.isBlank()) return 0;
        try {
            var list = objectMapper.readValue(snapshot, List.class);
            return list.size();
        } catch (Exception e) {
            return 0;
        }
    }

    private String buildIntegrationSnapshot(LtcIntegrationContext ctx) {
        try {
            LtcTadaEntitlement tada = ctx.tadaEntitlement();
            java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("allMandatoryDataPresent", ctx.allMandatoryDataPresent());
            m.put("missingDataReasons", ctx.missingDataReasons());
            m.put("homeTownResolvable", ctx.homeTown().resolvable());
            m.put("homeTownSource", ctx.homeTown().homeTownSource() != null ? ctx.homeTown().homeTownSource() : "");
            m.put("tadaConfigurationState", tada.configurationState());
            m.put("tadaJourneyMode", tada.selectedJourneyMode());
            m.put("tadaTravelCategory", tada.selectedTravelCategory());
            m.put("tadaAdmissible", tada.admissible());
            return objectMapper.writeValueAsString(m);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String buildTadaJourneySnapshot(LtcTadaEntitlement tada, LocalDate businessDate) {
        try {
            java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("configurationState", tada.configurationState());
            m.put("resolvable", tada.resolvable());
            m.put("admissible", tada.admissible());
            m.put("businessDate", businessDate != null ? businessDate.toString() : null);
            m.put("policyId", tada.policyId());
            m.put("policyCode", tada.policyCode());
            m.put("policyVersion", tada.policyVersion());
            m.put("policyEffectiveFrom", tada.policyEffectiveFrom() != null ? tada.policyEffectiveFrom().toString() : null);
            m.put("policyEffectiveTo", tada.policyEffectiveTo() != null ? tada.policyEffectiveTo().toString() : null);
            m.put("journeyRowId", tada.journeyRowId());
            m.put("gradeScaleId", tada.gradeScaleId());
            m.put("gradeScaleCode", tada.gradeScaleCode());
            m.put("journeyMode", tada.selectedJourneyMode());
            m.put("travelCategory", tada.selectedTravelCategory());
            m.put("classCode", tada.classCode());
            m.put("classLabel", tada.classLabel());
            m.put("fareBasis", tada.fareBasis());
            m.put("fareLimit", tada.fareLimit());
            m.put("conditions", tada.conditions());
            m.put("derivedFrom", tada.derivedFrom());
            return objectMapper.writeValueAsString(m);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Immutable per-leg TA/DA journey evidence, frozen at sanction time. Stored in the same
     * {@code ltc_sanction_ledger.tada_journey_snapshot} column as the single-leg snapshot — a
     * later policy change can never rewrite this historical record.
     */
    private String buildJourneyLegsSnapshot(List<LtcJourneyLegResponse> legs, LocalDate businessDate) {
        try {
            List<java.util.Map<String, Object>> arr = legs.stream().map(l -> {
                java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("sequenceNo", l.sequenceNo());
                m.put("from", l.fromPlace());
                m.put("to", l.toPlace());
                m.put("journeyDate", l.journeyDate() != null ? l.journeyDate().toString() : null);
                m.put("journeyMode", l.journeyMode());
                m.put("travelCategory", l.travelCategory());
                m.put("resolutionState", l.resolutionState());
                m.put("resolvedClassCode", l.resolvedClassCode());
                m.put("resolvedClassLabel", l.resolvedClassLabel());
                m.put("resolvedPolicyCode", l.resolvedPolicyCode());
                m.put("resolvedPolicyVersion", l.resolvedPolicyVersion());
                return (java.util.Map<String, Object>) m;
            }).toList();
            java.util.LinkedHashMap<String, Object> root = new java.util.LinkedHashMap<>();
            root.put("multiModal", true);
            root.put("businessDate", businessDate != null ? businessDate.toString() : null);
            root.put("legs", arr);
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            return null;
        }
    }

    private String buildSupplementaryData(LtcSanctionResponse sanction, LtcIntegrationContext ctx) {
        try {
            return objectMapper.writeValueAsString(java.util.Map.of(
                    "sanctionReference", sanction.sanctionReference(),
                    "sanctionId", sanction.id(),
                    "tadaConfigurationState", ctx.tadaEntitlement().configurationState()
            ));
        } catch (Exception e) {
            return "{}";
        }
    }
}
