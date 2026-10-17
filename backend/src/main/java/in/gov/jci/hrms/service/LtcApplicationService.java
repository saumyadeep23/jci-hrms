package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcApplicationRequest;
import in.gov.jci.hrms.dto.LtcApplicationResponse;
import in.gov.jci.hrms.dto.LtcTravellerCandidate;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcApplicationAction;
import in.gov.jci.hrms.entity.LtcApplicationActionType;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcApplicationActionRepository;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.ApplicationRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * LTC-3 Employee Portal service.
 *
 * <p>Handles draft creation, update, submission and resubmission.
 * Entitlement lifecycle: AVAILABLE → RESERVED at SUBMIT; released on RETURN or REJECT.
 *
 * <p>Conflict routing is computed at submission time and stored immutably:
 * <ul>
 *   <li>HR_ADMIN applicant → CONFLICT_HR_ADMIN (HR_MAKER_PERS scrutinizes, HR_ADMIN_PERS sanctions)</li>
 *   <li>HR_ADMIN_PERS applicant → CONFLICT_HR_ADMIN_PERS (HR_MAKER_PERS scrutinizes, HR_ADMIN sanctions)</li>
 *   <li>Otherwise → NORMAL (HR_ADMIN_PERS scrutinizes, HR_ADMIN sanctions)</li>
 * </ul>
 */
@Service
public class LtcApplicationService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter REF_FMT = DateTimeFormatter.ofPattern("yyyy/MM");

    private final LtcApplicationRepository applicationRepository;
    private final LtcApplicationActionRepository actionRepository;
    private final LtcEntitlementLedgerRepository entitlementRepository;
    private final EmployeeRepository employeeRepository;
    private final LtcIntegrationService integrationService;
    private final LtcEntitlementService entitlementService;
    private final UserRoleAssignmentRepository assignmentRepository;
    private final ObjectMapper objectMapper;

    private Clock clock = Clock.system(IST);

    public LtcApplicationService(
            LtcApplicationRepository applicationRepository,
            LtcApplicationActionRepository actionRepository,
            LtcEntitlementLedgerRepository entitlementRepository,
            EmployeeRepository employeeRepository,
            LtcIntegrationService integrationService,
            LtcEntitlementService entitlementService,
            UserRoleAssignmentRepository assignmentRepository,
            ObjectMapper objectMapper) {
        this.applicationRepository = applicationRepository;
        this.actionRepository = actionRepository;
        this.entitlementRepository = entitlementRepository;
        this.employeeRepository = employeeRepository;
        this.integrationService = integrationService;
        this.entitlementService = entitlementService;
        this.assignmentRepository = assignmentRepository;
        this.objectMapper = objectMapper;
    }

    public void setClock(Clock clock) { this.clock = clock; }

    // ---- Read ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public LtcApplicationResponse getApplication(Long applicationId) {
        return toResponse(requireApplication(applicationId));
    }

    @Transactional(readOnly = true)
    public List<LtcApplicationResponse> getMyApplications(String employeeCode) {
        Employee emp = requireEmployeeByCode(employeeCode);
        return applicationRepository.findByEmployeeIdOrderByCreatedAtDesc(emp.getId())
                .stream().map(this::toResponse).toList();
    }

    // ---- Create draft -------------------------------------------------------

    @Transactional
    public LtcApplicationResponse createDraft(LtcApplicationRequest req, String actorEmployeeCode) {
        if (req.entitlementId() == null) {
            throw new BusinessRuleViolationException("entitlementId is required");
        }
        Employee applicant = requireEmployeeByCode(actorEmployeeCode);
        LtcEntitlementLedger entitlement = requireEntitlementForEmployee(req.entitlementId(), applicant.getId());

        LtcApplication app = new LtcApplication();
        app.setEmployee(applicant);
        app.setEmployeeCode(applicant.getEmployeeCode());
        app.setEntitlement(entitlement);
        app.setLtcType(entitlement.getEntitlementType());
        applyDraftFields(app, req);
        return toResponse(applicationRepository.save(app));
    }

    // ---- Update draft -------------------------------------------------------

    @Transactional
    public LtcApplicationResponse updateDraft(Long applicationId, LtcApplicationRequest req,
                                               String actorEmployeeCode) {
        LtcApplication app = requireOwnedApplicationForUpdate(applicationId, actorEmployeeCode);
        if (app.getStatus() != LtcApplicationStatus.DRAFT && app.getStatus() != LtcApplicationStatus.RETURNED) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " cannot be edited in status " + app.getStatus());
        }
        if (req.entitlementId() != null && !req.entitlementId().equals(app.getEntitlement().getId())) {
            LtcEntitlementLedger ent = requireEntitlementForEmployee(req.entitlementId(), app.getEmployee().getId());
            app.setEntitlement(ent);
            app.setLtcType(ent.getEntitlementType());
        }
        applyDraftFields(app, req);
        return toResponse(applicationRepository.save(app));
    }

    // ---- Submit -------------------------------------------------------------

    /**
     * Submits a DRAFT application.
     *
     * <p>Validates: advance window, entitlement AVAILABLE, ALMS leave state, traveller eligibility.
     * Computes and freezes scrutiny route. Reserves entitlement atomically.
     */
    @Transactional
    public LtcApplicationResponse submit(Long applicationId, String actorEmployeeCode, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessRuleViolationException("idempotencyKey is required for submit");
        }

        var existing = applicationRepository.findBySubmitIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            if (!existing.get().getId().equals(applicationId) || !existing.get().getEmployeeCode().equals(actorEmployeeCode)) {
                throw new BusinessRuleViolationException("Idempotency key belongs to a different application");
            }
            return toResponse(existing.get());
        }

        LtcApplication app = requireOwnedApplicationForUpdate(applicationId, actorEmployeeCode);
        if (app.getStatus() != LtcApplicationStatus.DRAFT) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " cannot be submitted from status " + app.getStatus());
        }

        validateForSubmit(app);
        LtcApplicationStatus prev = app.getStatus();
        LocalDate today = LocalDate.now(clock);

        app.setScrutinyRoute(computeScrutinyRoute(app.getEmployee().getId()));
        app.setAdvance(today.isBefore(app.getEntitlement().getOriginalValidityStart()));

        // Refresh travellers snapshot against current PIMS approved list
        app.setTravellersSnapshot(buildTravellersSnapshot(app));

        entitlementService.reserve(app.getEntitlement().getId(), today);

        long seq = applicationRepository.nextApplicationRefSeq();
        app.setApplicationRef("LTC-APP/" + ZonedDateTime.now(clock).format(REF_FMT) + "/" + String.format("%06d", seq));
        app.setStatus(LtcApplicationStatus.SUBMITTED);
        app.setSubmittedAt(Instant.now(clock));
        app.setSubmitIdempotencyKey(idempotencyKey);

        applicationRepository.save(app);
        recordAction(app, LtcApplicationActionType.SUBMIT,
                app.getEmployee().getId(), app.getEmployeeCode(),
                prev, LtcApplicationStatus.SUBMITTED, null, null);
        return toResponse(app);
    }

    // ---- Resubmit (from RETURNED) -------------------------------------------

    @Transactional
    public LtcApplicationResponse resubmit(Long applicationId, String actorEmployeeCode,
                                            String remarks, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessRuleViolationException("idempotencyKey is required for resubmit");
        }

        var existing = applicationRepository.findBySubmitIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            if (!existing.get().getId().equals(applicationId) || !existing.get().getEmployeeCode().equals(actorEmployeeCode)) {
                throw new BusinessRuleViolationException("Idempotency key belongs to a different application");
            }
            return toResponse(existing.get());
        }

        LtcApplication app = requireOwnedApplicationForUpdate(applicationId, actorEmployeeCode);
        if (app.getStatus() != LtcApplicationStatus.RETURNED) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " cannot be resubmitted from status " + app.getStatus());
        }

        validateForSubmit(app);
        LtcApplicationStatus prev = app.getStatus();
        LocalDate today = LocalDate.now(clock);

        app.setTravellersSnapshot(buildTravellersSnapshot(app));

        entitlementService.reserve(app.getEntitlement().getId(), today);

        if (remarks != null && !remarks.isBlank()) app.setApplicationRemarks(remarks);
        app.setStatus(LtcApplicationStatus.SUBMITTED);
        app.setSubmittedAt(Instant.now(clock));
        app.setSubmitIdempotencyKey(idempotencyKey);

        applicationRepository.save(app);
        recordAction(app, LtcApplicationActionType.RESUBMIT,
                app.getEmployee().getId(), app.getEmployeeCode(),
                prev, LtcApplicationStatus.SUBMITTED, remarks, null);
        return toResponse(app);
    }

    // ---- Validation ---------------------------------------------------------

    private void validateForSubmit(LtcApplication app) {
        if (app.getJourneyFrom() == null || app.getJourneyFrom().isBlank()) {
            throw new BusinessRuleViolationException("journeyFrom is required before submission");
        }
        if (app.getJourneyTo() == null || app.getJourneyTo().isBlank()) {
            throw new BusinessRuleViolationException("journeyTo is required before submission");
        }

        LtcEntitlementLedger ent = app.getEntitlement();
        LocalDate today = LocalDate.now(clock);
        LocalDate windowOpen = ent.getOriginalValidityStart().minusMonths(3);
        LocalDate windowEnd = ent.effectiveValidityEnd();

        if (today.isBefore(windowOpen)) {
            throw new BusinessRuleViolationException(
                    "Application window opens on " + windowOpen
                    + " (3 calendar months before entitlement period start)");
        }
        if (today.isAfter(windowEnd)) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + ent.getId() + " validity expired on " + windowEnd);
        }
        if (ent.getStatus() != LtcEntitlementStatus.AVAILABLE) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + ent.getId() + " is not AVAILABLE (status: " + ent.getStatus() + ")");
        }
        if (app.getAlmsLeaveApplicationId() != null) {
            var lv = integrationService.validateLeave(
                    app.getEmployee().getId(), app.getAlmsLeaveApplicationId(), false);
            if (!lv.validForReference()) {
                throw new BusinessRuleViolationException(
                        "Linked ALMS leave " + app.getAlmsLeaveApplicationId()
                        + " is not valid for LTC: " + lv.validationMessage());
            }
        }
    }

    // ---- Conflict routing ---------------------------------------------------

    String computeScrutinyRoute(Long applicantEmployeeId) {
        if (!assignmentRepository.findActiveAssignmentsByEmployeeAndRole(
                applicantEmployeeId, ApplicationRole.HR_ADMIN).isEmpty()) {
            return "CONFLICT_HR_ADMIN";
        }
        if (!assignmentRepository.findActiveAssignmentsByEmployeeAndRole(
                applicantEmployeeId, ApplicationRole.HR_ADMIN_PERS).isEmpty()) {
            return "CONFLICT_HR_ADMIN_PERS";
        }
        return "NORMAL";
    }

    // ---- Travellers snapshot ------------------------------------------------

    private String buildTravellersSnapshot(LtcApplication app) {
        try {
            var approved = integrationService.resolveApprovedTravellers(app.getEmployee().getId());
            // Parse existing snapshot IDs to filter
            List<Long> storedIds = parseTravellerIds(app.getTravellersSnapshot());
            boolean includeSelf = includesSelf(app.getTravellersSnapshot());
            Set<Long> approvedIds = approved.stream()
                    .map(LtcTravellerCandidate::dependentId)
                    .collect(Collectors.toSet());
            List<Long> invalid = storedIds.stream().filter(id -> !approvedIds.contains(id)).toList();
            if (!invalid.isEmpty()) {
                throw new BusinessRuleViolationException(
                        "Previously selected travellers are no longer PIMS-approved dependants: " + invalid);
            }
            List<LtcTravellerCandidate> selected = approved.stream()
                    .filter(t -> storedIds.contains(t.dependentId()))
                    .toList();
            return travellerSnapshot(app.getEmployee(), selected, includeSelf);
        } catch (BusinessRuleViolationException ex) {
            throw ex;
        } catch (Exception ex) {
            return "[]";
        }
    }

    @SuppressWarnings("unchecked")
    private List<Long> parseTravellerIds(String snapshot) {
        if (snapshot == null || snapshot.isBlank() || "[]".equals(snapshot.trim())) return List.of();
        try {
            List<java.util.Map<String, Object>> list = objectMapper.readValue(snapshot, List.class);
            List<Long> ids = new ArrayList<>();
            for (var m : list) {
                Object did = m.get("dependentId");
                if (did != null) ids.add(Long.valueOf(String.valueOf(did)));
            }
            return ids;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** Old snapshots only contained dependant rows; those applications implicitly included the employee. */
    @SuppressWarnings("unchecked")
    private boolean includesSelf(String snapshot) {
        if (snapshot == null || snapshot.isBlank() || "[]".equals(snapshot.trim())) return true;
        try {
            List<Map<String, Object>> travellers = objectMapper.readValue(snapshot, List.class);
            boolean hasExplicitTravellerType = travellers.stream().anyMatch(t -> t.containsKey("travellerType"));
            return !hasExplicitTravellerType || travellers.stream()
                    .anyMatch(t -> "SELF".equals(String.valueOf(t.get("travellerType"))));
        } catch (Exception ex) {
            return true;
        }
    }

    private String travellerSnapshot(Employee employee, List<LtcTravellerCandidate> dependants, boolean includeSelf) throws Exception {
        List<Map<String, Object>> travellers = new ArrayList<>();
        if (includeSelf) {
            Map<String, Object> self = new LinkedHashMap<>();
            self.put("travellerType", "SELF");
            self.put("name", employee.getFullName() == null ? employee.displayName() : employee.getFullName());
            self.put("relationship", "SELF");
            travellers.add(self);
        }
        for (LtcTravellerCandidate dependant : dependants) {
            Map<String, Object> traveller = objectMapper.convertValue(dependant, Map.class);
            traveller.put("travellerType", "DEPENDENT");
            travellers.add(traveller);
        }
        return objectMapper.writeValueAsString(travellers);
    }

    // ---- Private helpers ----------------------------------------------------

    private LtcApplication requireApplication(Long id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + id));
    }

    private LtcApplication requireOwnedApplication(Long id, String employeeCode) {
        LtcApplication app = requireApplication(id);
        if (!app.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException(
                    "Application " + id + " does not belong to employee " + employeeCode);
        }
        return app;
    }

    private LtcApplication requireOwnedApplicationForUpdate(Long id, String employeeCode) {
        LtcApplication app = applicationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + id));
        if (!app.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException(
                    "Application " + id + " does not belong to employee " + employeeCode);
        }
        return app;
    }

    private LtcEntitlementLedger requireEntitlementForEmployee(Long entitlementId, Long employeeId) {
        LtcEntitlementLedger ent = entitlementRepository.findById(entitlementId)
                .orElseThrow(() -> new BusinessRuleViolationException("Entitlement not found: " + entitlementId));
        if (!ent.getEmployee().getId().equals(employeeId)) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + entitlementId + " does not belong to this employee");
        }
        return ent;
    }

    private Employee requireEmployeeByCode(String code) {
        return employeeRepository.findByEmployeeCode(code)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Employee not found: employee code " + code));
    }

    private void applyDraftFields(LtcApplication app, LtcApplicationRequest req) {
        if (req.journeyFrom() != null) app.setJourneyFrom(req.journeyFrom());
        if (req.journeyTo() != null) app.setJourneyTo(req.journeyTo());
        if (req.journeyStartDate() != null) app.setJourneyStartDate(req.journeyStartDate());
        if (req.journeyEndDate() != null) app.setJourneyEndDate(req.journeyEndDate());
        if (req.journeyMode() != null) app.setJourneyMode(req.journeyMode());
        if (req.travelCategory() != null) app.setTravelCategory(req.travelCategory());
        if (req.journeyBusinessDate() != null) app.setJourneyBusinessDate(req.journeyBusinessDate());
        if (req.almsLeaveApplicationId() != null) app.setAlmsLeaveApplicationId(req.almsLeaveApplicationId());
        if (req.remarks() != null) app.setApplicationRemarks(req.remarks());
        if (req.advanceRequested() != null) app.setAdvanceRequested(req.advanceRequested());
        if (req.placeToBeVisited() != null) app.setPlaceToBeVisited(req.placeToBeVisited());
        if (req.selectedTravellerIds() != null || req.includeSelf() != null) {
            // Validate and snapshot selected travellers
            try {
                var approved = integrationService.resolveApprovedTravellers(app.getEmployee().getId());
                Set<Long> approvedIds = approved.stream()
                        .map(LtcTravellerCandidate::dependentId)
                        .collect(Collectors.toSet());
                List<Long> requestedIds = req.selectedTravellerIds() == null
                        ? parseTravellerIds(app.getTravellersSnapshot()) : req.selectedTravellerIds();
                List<Long> invalid = requestedIds.stream()
                        .filter(id -> !approvedIds.contains(id)).toList();
                if (!invalid.isEmpty()) {
                    throw new BusinessRuleViolationException(
                            "Selected travellers are not PIMS-approved dependants: " + invalid);
                }
                List<LtcTravellerCandidate> selected = approved.stream()
                        .filter(t -> requestedIds.contains(t.dependentId())).toList();
                boolean includeSelf = req.includeSelf() == null
                        ? includesSelf(app.getTravellersSnapshot()) : req.includeSelf();
                app.setTravellersSnapshot(travellerSnapshot(app.getEmployee(), selected, includeSelf));
            } catch (BusinessRuleViolationException ex) {
                throw ex;
            } catch (Exception ex) {
                app.setTravellersSnapshot("[]");
            }
        }
    }

    void recordAction(LtcApplication app, LtcApplicationActionType actionType,
                      Long actorEmployeeId, String actorEmployeeCode,
                      LtcApplicationStatus from, LtcApplicationStatus to,
                      String reason, String supplementaryData) {
        LtcApplicationAction action = new LtcApplicationAction();
        action.setApplication(app);
        action.setActionType(actionType);
        action.setActorEmployeeId(actorEmployeeId);
        action.setActorEmployeeCode(actorEmployeeCode);
        action.setFromStatus(from);
        action.setToStatus(to);
        action.setActionReason(reason);
        action.setSupplementaryData(supplementaryData);
        actionRepository.save(action);
    }

    LtcApplicationResponse toResponse(LtcApplication app) {
        var ent = app.getEntitlement();
        String scrutinyOfficerCode = app.getScrutinyOfficer() != null
                ? app.getScrutinyOfficer().getEmployeeCode() : null;
        return new LtcApplicationResponse(
                app.getId(), app.getApplicationRef(),
                app.getEmployee().getId(), app.getEmployeeCode(),
                ent.getId(), app.getLtcType(),
                ent.getRegime(),
                ent.getBlockStartYear(), ent.getBlockEndYear(),
                ent.getSubBlockStartYear(), ent.getSubBlockEndYear(),
                ent.getOriginalValidityStart(), ent.effectiveValidityEnd(),
                app.getStatus().name(), app.getScrutinyRoute(), app.isAdvance(),
                app.getJourneyFrom(), app.getJourneyTo(),
                app.getJourneyStartDate(), app.getJourneyEndDate(),
                app.getJourneyMode(), app.getTravelCategory(), app.getJourneyBusinessDate(),
                app.getAdvanceRequested(), app.getPlaceToBeVisited(),
                app.getAlmsLeaveApplicationId(),
                app.getTravellersSnapshot(),
                app.getApplicationRemarks(),
                scrutinyOfficerCode,
                app.getSanctionId(),
                app.getCreatedAt(), app.getSubmittedAt(),
                app.getVersion());
    }
}
