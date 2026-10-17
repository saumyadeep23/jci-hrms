package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcEmployeeContext;
import in.gov.jci.hrms.dto.LtcHomeTownContext;
import in.gov.jci.hrms.dto.LtcIntegrationContext;
import in.gov.jci.hrms.dto.LtcLeaveValidation;
import in.gov.jci.hrms.dto.LtcTadaEntitlement;
import in.gov.jci.hrms.dto.LtcTravellerCandidate;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeDependentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * LTC-4 Cross-Module Integration Layer.
 *
 * <p>Provides a clean facade through which the LTC workflow consumes authoritative
 * data from PIMS Core (employee/service facts, dependants, home town),
 * ALMS (leave application state) and JCI TA/DA (travel class entitlement).
 *
 * <p>Fail-closed contract: mandatory authoritative data that is absent or inconsistent
 * causes a {@link BusinessRuleViolationException}. The only silent fallback is the
 * frozen LTC-1 Home Town → Permanent Address rule. TA/DA entitlement is always sourced
 * from the JCI TA/DA module — LTC never derives it independently. When TA/DA has not
 * yet configured entitlement, {@link LtcTadaEntitlement#notConfigured()} is returned.
 *
 * <p>This service is read-only: it never creates, modifies or deletes any PIMS Core,
 * ALMS or TA/DA records.
 *
 * <p>Public API surface has two flavours:
 * <ul>
 *   <li><b>*ByCode</b> methods — accept Employee Code (e.g. "2801"); intended for
 *       HTTP controllers and user-facing lookup. Employee Code → internal ID resolution
 *       happens here.</li>
 *   <li>Internal Long-ID methods — accept the internal employee PK; intended for
 *       intra-service calls and tests that already hold the entity.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class LtcIntegrationService {

    private static final Logger log = LoggerFactory.getLogger(LtcIntegrationService.class);

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final EmployeeRepository employeeRepository;
    private final EmployeeAddressRepository addressRepository;
    private final EmployeeDependentRepository dependentRepository;
    private final LeaveApplicationRepository leaveApplicationRepository;
    private final TadaJourneyEntitlementAdapter tadaAdapter;

    private Clock clock = Clock.system(IST);

    public LtcIntegrationService(
            EmployeeRepository employeeRepository,
            EmployeeAddressRepository addressRepository,
            EmployeeDependentRepository dependentRepository,
            LeaveApplicationRepository leaveApplicationRepository,
            TadaJourneyEntitlementAdapter tadaAdapter) {
        this.employeeRepository = employeeRepository;
        this.addressRepository = addressRepository;
        this.dependentRepository = dependentRepository;
        this.leaveApplicationRepository = leaveApplicationRepository;
        this.tadaAdapter = tadaAdapter;
    }

    public void setClock(Clock clock) {
        this.clock = clock;
    }

    // ── Employee-code entry points (controller-facing) ────────────────────────

    public LtcEmployeeContext resolveEmployeeContextByCode(String employeeCode) {
        return resolveEmployeeContext(requireEmployeeByCode(employeeCode).getId());
    }

    public List<LtcTravellerCandidate> resolveApprovedTravellersByCode(String employeeCode) {
        return resolveApprovedTravellers(requireEmployeeByCode(employeeCode).getId());
    }

    public LtcHomeTownContext resolveHomeTownByCode(String employeeCode) {
        return resolveHomeTown(requireEmployeeByCode(employeeCode).getId());
    }

    public LtcTadaEntitlement resolveEntitlementByCode(String employeeCode) {
        return resolveEntitlement(requireEmployeeByCode(employeeCode).getId(), null, null, null);
    }

    public LtcTadaEntitlement resolveEntitlementByCode(String employeeCode, String journeyMode, String travelCategory, LocalDate businessDate) {
        return resolveEntitlement(requireEmployeeByCode(employeeCode).getId(), journeyMode, travelCategory, businessDate);
    }

    public LtcLeaveValidation validateLeaveByCode(String employeeCode, Long leaveApplicationId, boolean requireSanctioned) {
        return validateLeave(requireEmployeeByCode(employeeCode).getId(), leaveApplicationId, requireSanctioned);
    }

    public LtcLeaveValidation revalidateLeaveForSanctionByCode(String employeeCode, Long leaveApplicationId) {
        return revalidateLeaveForSanction(requireEmployeeByCode(employeeCode).getId(), leaveApplicationId);
    }

    public LtcIntegrationContext resolveFullContextByCode(String employeeCode, Long leaveApplicationId) {
        return resolveFullContext(requireEmployeeByCode(employeeCode).getId(), leaveApplicationId, null, null, null);
    }

    public LtcIntegrationContext resolveFullContextByCode(String employeeCode, Long leaveApplicationId,
            String journeyMode, String travelCategory, LocalDate businessDate) {
        return resolveFullContext(requireEmployeeByCode(employeeCode).getId(), leaveApplicationId, journeyMode, travelCategory, businessDate);
    }

    // ── PIMS Core ──────────────────────────────────────────────────────────────

    /**
     * Resolves authoritative employee service facts from PIMS Core.
     * Fails closed if the employee does not exist.
     */
    public LtcEmployeeContext resolveEmployeeContext(Long employeeId) {
        Employee emp = requireEmployee(employeeId);
        return buildEmployeeContext(emp);
    }

    /**
     * Returns approved dependants (is_dependent=true) as eligible traveller candidates.
     * Unapproved dependants (is_dependent=false) are excluded per PIMS Core semantics.
     */
    public List<LtcTravellerCandidate> resolveApprovedTravellers(Long employeeId) {
        requireEmployee(employeeId);
        return dependentRepository.findByEmployeeId(employeeId).stream()
                .filter(d -> d.isDependent())
                .map(d -> new LtcTravellerCandidate(
                        d.getId(),
                        d.getName(),
                        d.getRelationship() != null ? d.getRelationship().name() : null,
                        d.getDateOfBirth(),
                        d.getGender() != null ? d.getGender().name() : null,
                        d.isDivyang()))
                .toList();
    }

    /**
     * Resolves the LTC Home Town per the frozen LTC-1 rule:
     * employees.ltc_home_town (primary) → Permanent Address (fallback only; never persisted).
     * Returns {@link LtcHomeTownContext#missing()} when neither source is available.
     */
    public LtcHomeTownContext resolveHomeTown(Long employeeId) {
        Employee emp = requireEmployee(employeeId);

        if (emp.getLtcHomeTown() != null && !emp.getLtcHomeTown().isBlank()) {
            return LtcHomeTownContext.resolved(emp.getLtcHomeTown(), LtcHomeTownContext.SOURCE_LTC_HOME_TOWN);
        }

        Optional<String> permanentCity = addressRepository
                .findByEmployeeIdAndAddressType(employeeId, AddressType.PERMANENT)
                .map(a -> String.join(", ", notBlank(a.getCity()), notBlank(a.getDistrict()), notBlank(a.getState()))
                        .replace(", , ", ", ").replaceAll("^,\\s*|,\\s*$", "").trim());

        return permanentCity
                .filter(s -> !s.isBlank())
                .map(s -> LtcHomeTownContext.resolved(s, LtcHomeTownContext.SOURCE_PERMANENT_ADDRESS))
                .orElse(LtcHomeTownContext.missing());
    }

    // ── ALMS ──────────────────────────────────────────────────────────────────

    /**
     * Validates a leave application reference for LTC.
     *
     * <p>LTC may reference leave in PENDING_APPROVAL or APPROVED state.
     * Any other state (DRAFT/REJECTED/CANCELLED/CONVERTED) is disqualified.
     *
     * @param requireSanctioned if true, the leave must be APPROVED; PENDING_APPROVAL is rejected.
     */
    public LtcLeaveValidation validateLeave(Long employeeId, Long leaveApplicationId, boolean requireSanctioned) {
        requireEmployee(employeeId);
        Instant revalidatedAt = Instant.now(clock);

        Optional<LeaveApplication> leaveOpt = leaveApplicationRepository.findById(leaveApplicationId);
        if (leaveOpt.isEmpty()) {
            return new LtcLeaveValidation(
                    leaveApplicationId, null, null, null, null,
                    LtcLeaveValidation.LeaveState.NOT_FOUND.name(),
                    false, false,
                    "Leave application " + leaveApplicationId + " not found",
                    revalidatedAt);
        }

        LeaveApplication leave = leaveOpt.get();

        if (!leave.getEmployee().getId().equals(employeeId)) {
            log.warn("LTC-4 integration: leave {} belongs to employee {} not {}",
                    leaveApplicationId, leave.getEmployee().getId(), employeeId);
            return new LtcLeaveValidation(
                    leaveApplicationId,
                    leave.getLeaveType().getCode(),
                    leave.getLeaveType().getName(),
                    leave.getStartDate(), leave.getEndDate(),
                    LtcLeaveValidation.LeaveState.EMPLOYEE_MISMATCH.name(),
                    false, false,
                    "Leave " + leaveApplicationId + " belongs to a different employee",
                    revalidatedAt);
        }

        LeaveApplicationStatus status = leave.getStatus();
        boolean validForReference = (status == LeaveApplicationStatus.PENDING_APPROVAL
                || status == LeaveApplicationStatus.APPROVED);
        boolean validForSanction  = (status == LeaveApplicationStatus.APPROVED);

        String rawState;
        String message;
        if (status == LeaveApplicationStatus.APPROVED) {
            rawState = LtcLeaveValidation.LeaveState.SANCTIONED.name();
            message  = "Leave is sanctioned (APPROVED) — valid for LTC reference and sanction";
        } else if (status == LeaveApplicationStatus.PENDING_APPROVAL) {
            rawState = LtcLeaveValidation.LeaveState.PENDING.name();
            message  = requireSanctioned
                    ? "Leave is pending approval — APPROVED required for sanction-time revalidation"
                    : "Leave is pending approval — valid for LTC reference only";
        } else {
            rawState = LtcLeaveValidation.LeaveState.DISQUALIFIED.name();
            message  = "Leave status " + status + " disqualifies it from LTC use";
        }

        if (requireSanctioned && !validForSanction) {
            log.warn("LTC-4 sanction revalidation FAILED: leave {} status {}", leaveApplicationId, status);
        }

        return new LtcLeaveValidation(
                leaveApplicationId,
                leave.getLeaveType().getCode(),
                leave.getLeaveType().getName(),
                leave.getStartDate(), leave.getEndDate(),
                rawState,
                validForReference, validForSanction,
                message,
                revalidatedAt);
    }

    /**
     * Revalidates leave immediately before sanction.
     * Fetches the current ALMS state — not a cached result.
     * Throws {@link BusinessRuleViolationException} if the leave is not APPROVED.
     */
    public LtcLeaveValidation revalidateLeaveForSanction(Long employeeId, Long leaveApplicationId) {
        LtcLeaveValidation result = validateLeave(employeeId, leaveApplicationId, true);
        if (!result.validForSanction()) {
            throw new BusinessRuleViolationException(
                    "LTC sanction-time leave revalidation failed for leave "
                    + leaveApplicationId + ": " + result.validationMessage());
        }
        return result;
    }

    // ── JCI TA/DA ─────────────────────────────────────────────────────────────

    /**
     * Resolves the JCI TA/DA travel mode and class entitlement for LTC.
     *
     * <p>When journeyMode/travelCategory/businessDate are provided, delegates to the
     * TA/DA adapter for specific mode+category resolution. When null, performs a
     * general configurability check (policy exists + grade scale present).
     *
     * <p>Fail-closed: unknown employee, missing grade scale, missing/inactive policy,
     * missing row or non-admissible selection all produce non-resolvable results.
     * LTC never derives travel class independently.
     */
    public LtcTadaEntitlement resolveEntitlement(Long employeeId) {
        return resolveEntitlement(employeeId, null, null, null);
    }

    public LtcTadaEntitlement resolveEntitlement(Long employeeId, String journeyMode, String travelCategory, LocalDate businessDate) {
        Employee emp = requireEmployee(employeeId);
        GradeScaleMaster gradeScale = resolveCurrentGradeScale(emp);
        LocalDate effectiveDate = businessDate != null ? businessDate : LocalDate.now(clock);

        if (journeyMode != null && travelCategory != null) {
            return tadaAdapter.resolve(gradeScale, journeyMode, travelCategory, effectiveDate);
        }
        return tadaAdapter.resolveGeneral(gradeScale, effectiveDate);
    }

    // ── Facade ────────────────────────────────────────────────────────────────

    /**
     * Resolves the full LTC-4 integration context for snapshot input to LTC-2/6 sanction.
     *
     * <p>journeyMode/travelCategory/businessDate are optional. When provided, the TA/DA
     * entitlement is resolved specifically for the selected mode/category. When null, a
     * general configurability check is performed.
     */
    public LtcIntegrationContext resolveFullContext(Long employeeId, Long leaveApplicationId) {
        return resolveFullContext(employeeId, leaveApplicationId, null, null, null);
    }

    public LtcIntegrationContext resolveFullContext(Long employeeId, Long leaveApplicationId,
            String journeyMode, String travelCategory, LocalDate businessDate) {
        Employee emp = requireEmployee(employeeId);

        LtcEmployeeContext empCtx = buildEmployeeContext(emp);
        LtcHomeTownContext homeTown = resolveHomeTown(employeeId);
        List<LtcTravellerCandidate> travellers = resolveApprovedTravellers(employeeId);
        LtcLeaveValidation leaveValidation = leaveApplicationId != null
                ? validateLeave(employeeId, leaveApplicationId, false)
                : null;
        LtcTadaEntitlement tada = resolveEntitlement(employeeId, journeyMode, travelCategory, businessDate);

        List<String> reasons = new ArrayList<>();
        if (!homeTown.resolvable()) {
            reasons.add("Home Town not resolvable: no ltc_home_town and no permanent address on record");
        }
        if (!tada.resolvable()) {
            reasons.add("TA/DA entitlement not resolvable: " + tada.derivedFrom());
        }
        if (leaveValidation != null && !leaveValidation.validForReference()) {
            reasons.add("ALMS leave " + leaveApplicationId + " is not in a valid state: " + leaveValidation.validationMessage());
        }

        return new LtcIntegrationContext(
                empCtx, homeTown, travellers, leaveValidation, tada,
                reasons.isEmpty(), reasons);
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private Employee requireEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Employee not found for LTC integration: " + employeeId));
    }

    private Employee requireEmployeeByCode(String employeeCode) {
        return employeeRepository.findByEmployeeCode(employeeCode)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Employee not found for LTC integration: employee code " + employeeCode));
    }

    private LtcEmployeeContext buildEmployeeContext(Employee emp) {
        Designation designation = emp.getDesignation();
        GradeScaleMaster scale = designation != null ? designation.getGradeScale() : null;
        return new LtcEmployeeContext(
                emp.getId(),
                emp.getEmployeeCode(),
                emp.getFirstName() + (emp.getLastName() != null ? " " + emp.getLastName() : ""),
                emp.getDateOfJoining(),
                emp.getDepartment() != null ? emp.getDepartment().getCode() : null,
                emp.getDepartment() != null ? emp.getDepartment().getName() : null,
                designation != null ? designation.getTitle() : null,
                scale != null ? scale.getScaleCode() : null,
                scale != null && scale.getCadre() != null ? scale.getCadre().name() : null,
                scale != null && scale.isBoardLevel(),
                scale != null ? scale.getHierarchyLevel() : null,
                emp.getStatus() != null ? emp.getStatus().name() : null,
                emp.getOfficialMobile() != null && !emp.getOfficialMobile().isBlank()
                        ? emp.getOfficialMobile() : emp.getPhone());
    }

    /**
     * Resolves the employee's current grade scale from their designation.
     * Returns null if no designation or no grade scale is assigned.
     */
    private GradeScaleMaster resolveCurrentGradeScale(Employee emp) {
        Designation desig = emp.getDesignation();
        return desig != null ? desig.getGradeScale() : null;
    }

    private static String notBlank(String s) {
        return s != null ? s : "";
    }
}
