package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcEligibilityResult;
import in.gov.jci.hrms.dto.LtcEligibilityResult.CarryForwardPolicyContext;
import in.gov.jci.hrms.dto.LtcEligibilityResult.LtcBlockContext;
import in.gov.jci.hrms.dto.LtcEligibilityResult.RuleVersionRef;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.LtcEligibilityDecision;
import in.gov.jci.hrms.entity.LtcEligibilityEvaluation;
import in.gov.jci.hrms.entity.LtcEligibilityReasonCode;
import in.gov.jci.hrms.entity.LtcHomeTownSource;
import in.gov.jci.hrms.entity.LtcMetroAreaLocality;
import in.gov.jci.hrms.entity.LtcPolicyRule;
import in.gov.jci.hrms.entity.LtcRuleStatus;
import in.gov.jci.hrms.entity.LtcRuleType;
import in.gov.jci.hrms.entity.LtcDispensationEffectType;
import in.gov.jci.hrms.entity.LtcSpecialDispensation;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcEligibilityEvaluationRepository;
import in.gov.jci.hrms.repository.LtcMetroAreaLocalityRepository;
import in.gov.jci.hrms.repository.LtcPolicyRuleRepository;
import in.gov.jci.hrms.repository.LtcSpecialDispensationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Authoritative LTC eligibility engine.
 *
 * <p>All evaluation uses Asia/Kolkata (IST). Never guesses — fail-closed on
 * any unresolved or malformed configuration. Audit-logs every evaluation.
 *
 * <p>Home Town resolution order (per JCI decision):
 * <ol>
 *   <li>Dedicated LTC Home Town in PIMS Core (employees.ltc_home_town) — authoritative.</li>
 *   <li>Permanent Address (PIMS Core) — fallback only; never persisted as declared LTC Home Town.</li>
 *   <li>Neither present → POLICY_UNRESOLVED + HOME_TOWN_FACT_MISSING.</li>
 * </ol>
 *
 * <p>Fresh-recruit regime: per DoPT FAQ 31011/7/2013-Estt.(A-IV) dated 26-09-2014,
 * covers the first TWO personal 4-year blocks (8 annual occasions). Occasions in
 * service years 4 and 8 are LTC-Anywhere in India; all others are LTC-Home Town.
 * Ordinary block cycle commences from year 9.
 *
 * <p>This is a POLICY/ELIGIBILITY engine only. No application workflow,
 * block ledger, sanction, withdrawal, TA/DA, or reimbursement logic lives here.
 */
@Service
@Transactional(readOnly = true)
public class LtcEligibilityService {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final EmployeeRepository employeeRepository;
    private final EmployeeAddressRepository addressRepository;
    private final LtcPolicyRuleRepository ruleRepository;
    private final LtcSpecialDispensationRepository dispensationRepository;
    private final LtcEligibilityEvaluationRepository evaluationRepository;
    private final LtcMetroAreaLocalityRepository metroAreaLocalityRepository;
    private final ObjectMapper objectMapper;

    private Clock clock = Clock.system(IST);

    public LtcEligibilityService(
            EmployeeRepository employeeRepository,
            EmployeeAddressRepository addressRepository,
            LtcPolicyRuleRepository ruleRepository,
            LtcSpecialDispensationRepository dispensationRepository,
            LtcEligibilityEvaluationRepository evaluationRepository,
            LtcMetroAreaLocalityRepository metroAreaLocalityRepository,
            ObjectMapper objectMapper) {
        this.employeeRepository = employeeRepository;
        this.addressRepository = addressRepository;
        this.ruleRepository = ruleRepository;
        this.dispensationRepository = dispensationRepository;
        this.evaluationRepository = evaluationRepository;
        this.metroAreaLocalityRepository = metroAreaLocalityRepository;
        this.objectMapper = objectMapper;
    }

    /** For test clock injection only. */
    public void setClock(Clock clock) { this.clock = clock; }

    /**
     * Evaluates LTC eligibility for an employee as of the given IST date.
     * All employee/PIMS facts are resolved server-side; client-supplied facts are not trusted.
     *
     * @param employeeId    the target employee
     * @param evaluationDate the IST date for eligibility assessment
     * @param requestedBy   the ApplicationUser id requesting the evaluation (for audit); may be null
     */
    @Transactional
    public LtcEligibilityResult evaluate(Long employeeId, LocalDate evaluationDate, Long requestedBy) {
        ZonedDateTime evaluatedAt = ZonedDateTime.now(clock);

        var reasonCodes  = new ArrayList<LtcEligibilityReasonCode>();
        var explanations = new ArrayList<String>();
        var ruleVersions = new ArrayList<RuleVersionRef>();
        var prerequisites = new ArrayList<String>();

        // --- 1. Resolve employee ---
        Employee employee = employeeRepository.findById(employeeId).orElse(null);
        if (employee == null) {
            // Cannot persist an audit record for a non-existent employee (FK constraint).
            return new LtcEligibilityResult(
                    employeeId, evaluationDate, LtcEligibilityDecision.INELIGIBLE,
                    List.of(LtcEligibilityReasonCode.EMPLOYEE_NOT_FOUND),
                    List.of("No employee found with id " + employeeId),
                    List.of(), List.of(), evaluatedAt, null, null, null, null);
        }
        if (employee.getStatus() != EmployeeStatus.ACTIVE) {
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.INELIGIBLE,
                    List.of(LtcEligibilityReasonCode.EMPLOYEE_NOT_ACTIVE),
                    List.of("Employee is not in ACTIVE status: " + employee.getStatus()),
                    List.of(), List.of(), null, null, null, null);
        }

        // --- 2. Resolve service qualification rule ---
        LtcEligibilityDecision serviceDecision = evaluateServiceQualification(
                employee, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (serviceDecision == LtcEligibilityDecision.INELIGIBLE) {
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.INELIGIBLE, reasonCodes, explanations, ruleVersions, prerequisites,
                    null, null, null, null);
        }
        if (serviceDecision == LtcEligibilityDecision.POLICY_UNRESOLVED) {
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                    null, null, null, null);
        }

        // --- 3. Resolve Home Town (PIMS Core priority chain) ---
        HomeTownResolution homeTownRes = resolveHomeTown(employee, prerequisites);
        if (homeTownRes == null) {
            reasonCodes.add(LtcEligibilityReasonCode.HOME_TOWN_FACT_MISSING);
            explanations.add("Neither LTC Home Town (employees.ltc_home_town) nor Permanent Address is recorded in "
                    + "PIMS Core for employee id " + employeeId
                    + ". At least one must be present. Prerequisite: LTC_HOME_TOWN_OR_PERMANENT_ADDRESS_REQUIRED.");
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                    null, null, null, null);
        }

        // --- 4. Resolve Home Town regime rule (fail-closed) ---
        evaluateHomeTownRegime(evaluationDate, reasonCodes, explanations, ruleVersions);
        if (hasUnresolvingCode(reasonCodes)) {
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                    homeTownRes.location(), homeTownRes.source(), null, null);
        }

        // --- 4b. EL encashment policy (JCI override — fail-closed) ---
        evaluateElEncashmentPolicy(evaluationDate, reasonCodes, explanations, ruleVersions);
        if (hasUnresolvingCode(reasonCodes)) {
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                    homeTownRes.location(), homeTownRes.source(), null, null);
        }

        // --- 5. Resolve fresh-recruit vs ordinary regime (fail-closed) ---
        boolean isFreshRecruit = evaluateFreshRecruitRegime(
                employee, evaluationDate, reasonCodes, explanations, ruleVersions);
        // Fail closed: if mandatory fresh-recruit rule is missing/conflicting, stop immediately.
        if (hasUnresolvingCode(reasonCodes)) {
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                    homeTownRes.location(), homeTownRes.source(), null, null);
        }

        long serviceMonths = ChronoUnit.MONTHS.between(employee.getDateOfJoining(), evaluationDate);
        long completedServiceYears = serviceMonths / 12;

        // --- 6. Block context and occasion type ---
        LtcBlockContext blockContext;
        if (isFreshRecruit) {
            String occasionType = computeFreshRecruitOccasionType(
                    completedServiceYears, evaluationDate, reasonCodes, explanations, ruleVersions);
            if (hasUnresolvingCode(reasonCodes)) {
                return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                        LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                        homeTownRes.location(), homeTownRes.source(), null, null);
            }
            blockContext = new LtcBlockContext(
                    "FRESH_RECRUIT", null, null, null, null, (int) completedServiceYears, occasionType);
        } else {
            blockContext = computeOrdinaryBlockContext(evaluationDate, reasonCodes, explanations, ruleVersions);
            if (blockContext == null) {
                return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                        LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                        homeTownRes.location(), homeTownRes.source(), null, null);
            }
        }

        // --- 7. Resolve Anywhere in India regime (ordinary only, fail-closed) ---
        if (!isFreshRecruit) {
            evaluateAnywhereInIndiaRegime(evaluationDate, reasonCodes, explanations, ruleVersions);
            if (hasUnresolvingCode(reasonCodes)) {
                return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                        LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                        homeTownRes.location(), homeTownRes.source(), blockContext, null);
            }
        }

        // --- 8. Resolve advance window and carry-forward policy ---
        evaluateAdvanceWindowPolicy(evaluationDate, reasonCodes, explanations, ruleVersions);
        CarryForwardPolicyContext carryForwardPolicy = null;
        if (!isFreshRecruit) {
            // Fresh-recruit annual entitlements lapse; ordinary carry-forward is automatic (Rule 10).
            carryForwardPolicy = evaluateCarryForwardPolicy(evaluationDate, reasonCodes, explanations, ruleVersions);
        }

        // --- 8b. Evaluate active special dispensations ---
        evaluateActiveDispensations(evaluationDate, reasonCodes, explanations);

        // --- 9. Final decision ---
        if (hasUnresolvingCode(reasonCodes)) {
            return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                    LtcEligibilityDecision.POLICY_UNRESOLVED, reasonCodes, explanations, ruleVersions, prerequisites,
                    homeTownRes.location(), homeTownRes.source(), blockContext, carryForwardPolicy);
        }

        if (!isFreshRecruit) {
            reasonCodes.add(LtcEligibilityReasonCode.ORDINARY_REGIME);
        }
        return persist(employee, evaluationDate, evaluatedAt, requestedBy,
                LtcEligibilityDecision.ELIGIBLE, reasonCodes, explanations, ruleVersions, prerequisites,
                homeTownRes.location(), homeTownRes.source(), blockContext, carryForwardPolicy);
    }

    /**
     * Resolves exactly one applicable mandatory rule.
     * <p>Returns empty (with reason codes added) when:
     * <ul>
     *   <li>0 effective ACTIVE rules → RULE_NOT_EFFECTIVE</li>
     *   <li>&gt;1 competing ACTIVE rules → CONFLICTING_POLICY_RULES (data integrity violation)</li>
     *   <li>Rule has unconfirmed authority/JCI applicability → RULE_APPLICABILITY_UNRESOLVED</li>
     * </ul>
     * Callers must check whether their reason codes now contain an unresolved marker and
     * propagate to POLICY_UNRESOLVED before continuing.
     */
    Optional<LtcPolicyRule> resolveMandatoryRule(
            LtcRuleType ruleType, LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        List<LtcPolicyRule> rules = ruleRepository.findEffectiveByType(ruleType, evaluationDate);

        if (rules.isEmpty()) {
            reasonCodes.add(LtcEligibilityReasonCode.RULE_NOT_EFFECTIVE);
            explanations.add("No effective " + ruleType + " rule for evaluation date " + evaluationDate
                    + ". Cannot determine eligibility — failing closed.");
            return Optional.empty();
        }
        if (rules.size() > 1) {
            reasonCodes.add(LtcEligibilityReasonCode.CONFLICTING_POLICY_RULES);
            explanations.add("Multiple competing " + ruleType + " rules (" + rules.size()
                    + ") are simultaneously effective on " + evaluationDate
                    + ". Data integrity violation — failing closed.");
            return Optional.empty();
        }

        LtcPolicyRule rule = rules.get(0);

        if (rule.getStatus() == LtcRuleStatus.DRAFT) {
            reasonCodes.add(LtcEligibilityReasonCode.POLICY_NOT_APPROVED);
            explanations.add(ruleType + " rule '" + rule.getRuleCode() + "' v" + rule.getVersion()
                    + " is in DRAFT status — not yet approved. Failing closed.");
            ruleVersions.add(new RuleVersionRef(rule.getRuleCode(), rule.getVersion(), rule.getTitle()));
            return Optional.empty();
        }
        if (!rule.isAuthorityConfirmed() || !rule.isJciApplicabilityConfirmed()) {
            reasonCodes.add(LtcEligibilityReasonCode.RULE_APPLICABILITY_UNRESOLVED);
            explanations.add(ruleType + " rule '" + rule.getRuleCode() + "' v" + rule.getVersion()
                    + " has unconfirmed authority or JCI applicability. Failing closed.");
            ruleVersions.add(new RuleVersionRef(rule.getRuleCode(), rule.getVersion(), rule.getTitle()));
            return Optional.empty();
        }

        ruleVersions.add(new RuleVersionRef(rule.getRuleCode(), rule.getVersion(), rule.getTitle()));
        return Optional.of(rule);
    }

    /** Returns true if the reason codes list contains any POLICY_UNRESOLVED marker. */
    private static boolean hasUnresolvingCode(List<LtcEligibilityReasonCode> codes) {
        return codes.stream().anyMatch(rc ->
                rc == LtcEligibilityReasonCode.RULE_NOT_EFFECTIVE ||
                rc == LtcEligibilityReasonCode.CONFLICTING_POLICY_RULES ||
                rc == LtcEligibilityReasonCode.CONFLICTING_RULE_VERSIONS ||
                rc == LtcEligibilityReasonCode.RULE_APPLICABILITY_UNRESOLVED ||
                rc == LtcEligibilityReasonCode.MALFORMED_RULE_PARAMETERS ||
                rc == LtcEligibilityReasonCode.POLICY_PARAMETER_MALFORMED ||
                rc == LtcEligibilityReasonCode.POLICY_NOT_APPROVED ||
                rc == LtcEligibilityReasonCode.CONFIGURATION_INCOMPLETE ||
                rc == LtcEligibilityReasonCode.SPECIAL_DISPENSATION_UNRESOLVED);
    }

    /**
     * Resolves the Home Town for LTC use according to JCI-defined priority:
     * <ol>
     *   <li>Dedicated LTC Home Town (employees.ltc_home_town) — takes precedence.</li>
     *   <li>Permanent Address city + state as provisional fallback.</li>
     *   <li>Returns null when neither is available; adds prerequisite.</li>
     * </ol>
     * Never writes back the fallback value as a declared LTC Home Town.
     */
    HomeTownResolution resolveHomeTown(Employee employee, List<String> prerequisites) {
        // Priority 1: dedicated LTC Home Town in PIMS Core
        String dedicated = employee.getLtcHomeTown();
        if (dedicated != null && !dedicated.isBlank()) {
            return new HomeTownResolution(dedicated.strip(), LtcHomeTownSource.LTC_HOME_TOWN);
        }
        // Priority 2: permanent address fallback
        var permAddr = addressRepository.findByEmployeeIdAndAddressType(employee.getId(), AddressType.PERMANENT);
        if (permAddr.isPresent()) {
            var addr = permAddr.get();
            String location = addr.getCity() + ", " + addr.getState();
            return new HomeTownResolution(location, LtcHomeTownSource.PERMANENT_ADDRESS_FALLBACK);
        }
        // Neither available
        prerequisites.add("LTC_HOME_TOWN_OR_PERMANENT_ADDRESS_REQUIRED");
        return null;
    }

    /** Immutable carrier for resolved home town value and its PIMS Core source. */
    record HomeTownResolution(String location, LtcHomeTownSource source) {}

    private LtcEligibilityDecision evaluateServiceQualification(
            Employee employee, LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        Optional<LtcPolicyRule> ruleOpt = resolveMandatoryRule(
                LtcRuleType.SERVICE_QUALIFICATION, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (ruleOpt.isEmpty()) {
            return LtcEligibilityDecision.POLICY_UNRESOLVED;
        }
        LtcPolicyRule rule = ruleOpt.get();

        int minMonths = extractIntParam(rule, "min_continuous_service_months", -1);
        if (minMonths < 0) {
            reasonCodes.add(LtcEligibilityReasonCode.MALFORMED_RULE_PARAMETERS);
            explanations.add("SERVICE_QUALIFICATION rule missing 'min_continuous_service_months' parameter.");
            return LtcEligibilityDecision.POLICY_UNRESOLVED;
        }

        long serviceMonths = ChronoUnit.MONTHS.between(employee.getDateOfJoining(), evaluationDate);
        if (serviceMonths < minMonths) {
            reasonCodes.add(LtcEligibilityReasonCode.SERVICE_REQUIREMENT_NOT_MET);
            explanations.add("Employee has " + serviceMonths + " months of service as of " + evaluationDate +
                    "; minimum required is " + minMonths + " months per rule '" + rule.getRuleCode() + "' v" + rule.getVersion() + ".");
            return LtcEligibilityDecision.INELIGIBLE;
        }

        return LtcEligibilityDecision.ELIGIBLE;
    }

    private void evaluateHomeTownRegime(
            LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        resolveMandatoryRule(LtcRuleType.HOME_TOWN_REGIME, evaluationDate, reasonCodes, explanations, ruleVersions);
    }

    private void evaluateElEncashmentPolicy(
            LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        Optional<LtcPolicyRule> ruleOpt = resolveMandatoryRule(
                LtcRuleType.EL_ENCASHMENT_OVERRIDE, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (ruleOpt.isEmpty()) return;
        LtcPolicyRule rule = ruleOpt.get();
        String applicable = extractStringParam(rule, "applicable", "true");
        if ("false".equals(applicable)) {
            reasonCodes.add(LtcEligibilityReasonCode.EL_ENCASHMENT_NOT_APPLICABLE);
            explanations.add("EL encashment with LTC is not applicable at JCI per '" + rule.getTitle() + "'.");
        }
    }

    /**
     * Determines whether the employee is in the fresh-recruit LTC regime.
     * Fail-closed: if the FRESH_RECRUIT_REGIME rule is missing or conflicting,
     * adds an unresolved reason code and returns false (caller must check for unresolved codes).
     */
    private boolean evaluateFreshRecruitRegime(
            Employee employee, LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        Optional<LtcPolicyRule> ruleOpt = resolveMandatoryRule(
                LtcRuleType.FRESH_RECRUIT_REGIME, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (ruleOpt.isEmpty()) {
            return false; // unresolved reason already added; caller must check hasUnresolvingCode
        }
        LtcPolicyRule rule = ruleOpt.get();

        int maxYearsForRegime = extractIntParam(rule, "max_service_years_for_regime", -1);
        if (maxYearsForRegime < 0) {
            reasonCodes.add(LtcEligibilityReasonCode.POLICY_PARAMETER_MALFORMED);
            explanations.add("FRESH_RECRUIT_REGIME rule missing 'max_service_years_for_regime' parameter.");
            return false;
        }

        long serviceMonths = ChronoUnit.MONTHS.between(employee.getDateOfJoining(), evaluationDate);
        long completedServiceYears = serviceMonths / 12;
        boolean isFreshRecruit = completedServiceYears <= maxYearsForRegime;
        if (isFreshRecruit) {
            reasonCodes.add(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
            explanations.add("Employee has completed " + completedServiceYears + " of " + maxYearsForRegime
                    + " personal block years. Fresh-recruit LTC regime applies per DoPT FAQ 31011/7/2013-Estt.(A-IV) dated 26-09-2014.");
        }
        return isFreshRecruit;
    }

    /**
     * Determines the occasion type for the current fresh-recruit service year.
     * Returns "HOME_TOWN" or "ANYWHERE_IN_INDIA", or null if the occasion pattern rule is absent.
     */
    private String computeFreshRecruitOccasionType(
            long completedServiceYears, LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        Optional<LtcPolicyRule> ruleOpt = resolveMandatoryRule(
                LtcRuleType.FRESH_RECRUIT_OCCASION_PATTERN, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (ruleOpt.isEmpty()) return null;
        LtcPolicyRule rule = ruleOpt.get();

        List<Integer> airYears = extractIntListParam(rule, "air_occasion_years");
        boolean isAir = airYears.contains((int) completedServiceYears);

        if (isAir) {
            reasonCodes.add(LtcEligibilityReasonCode.FRESH_RECRUIT_ANYWHERE_IN_INDIA_OCCASION);
            explanations.add("Fresh-recruit service year " + completedServiceYears
                    + " is an LTC-Anywhere in India occasion per DoPT FAQ 31011/7/2013-Estt.(A-IV).");
        } else {
            reasonCodes.add(LtcEligibilityReasonCode.FRESH_RECRUIT_HOME_TOWN_OCCASION);
            explanations.add("Fresh-recruit service year " + completedServiceYears
                    + " is an LTC-Home Town occasion per DoPT FAQ 31011/7/2013-Estt.(A-IV).");
        }
        return isAir ? "ANYWHERE_IN_INDIA" : "HOME_TOWN";
    }

    /**
     * Computes the ordinary DoPT block and sub-block context for the evaluation date.
     * Block anchor year is read from the BLOCK_DEFINITION rule (default 1986).
     */
    private LtcBlockContext computeOrdinaryBlockContext(
            LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        Optional<LtcPolicyRule> ruleOpt = resolveMandatoryRule(
                LtcRuleType.BLOCK_DEFINITION, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (ruleOpt.isEmpty()) return null;

        LtcPolicyRule blockRule = ruleOpt.get();

        int anchor  = extractIntParam(blockRule, "block_start_year", 1986);
        int evalYear = evaluationDate.getYear();
        int blockOffset    = ((evalYear - anchor) / 4) * 4;
        int blockStart     = anchor + blockOffset;
        int blockEnd       = blockStart + 3;
        int yearInBlock    = evalYear - blockStart;
        int subBlockStart  = blockStart + (yearInBlock / 2) * 2;
        int subBlockEnd    = subBlockStart + 1;

        return new LtcBlockContext("ORDINARY", blockStart, blockEnd, subBlockStart, subBlockEnd, null, null);
    }

    private void evaluateAnywhereInIndiaRegime(
            LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        resolveMandatoryRule(LtcRuleType.ANYWHERE_IN_INDIA_REGIME, evaluationDate, reasonCodes, explanations, ruleVersions);
    }

    private void evaluateAdvanceWindowPolicy(
            LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        Optional<LtcPolicyRule> advRuleOpt = resolveMandatoryRule(
                LtcRuleType.ADVANCE_WINDOW, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (advRuleOpt.isPresent()) {
            LtcPolicyRule rule = advRuleOpt.get();
            reasonCodes.add(LtcEligibilityReasonCode.ADVANCE_WINDOW_APPLICABLE);
            int months = extractIntParam(rule, "advance_months", 3);
            explanations.add("Advance application window: up to " + months + " calendar months before intended journey. Policy: " + rule.getTitle());
        }

        // ADVANCE_SANCTION is emitted as a supplementary signal (best-effort, not fail-closed)
        List<LtcPolicyRule> sanctRules = ruleRepository.findEffectiveByType(LtcRuleType.ADVANCE_SANCTION, evaluationDate);
        if (!sanctRules.isEmpty()) {
            LtcPolicyRule rule = sanctRules.get(0);
            if (rule.isAuthorityConfirmed() && rule.isJciApplicabilityConfirmed()) {
                reasonCodes.add(LtcEligibilityReasonCode.ADVANCE_SANCTION_APPLICABLE);
            }
            ruleVersions.add(new RuleVersionRef(rule.getRuleCode(), rule.getVersion(), rule.getTitle()));
        }
    }

    private CarryForwardPolicyContext evaluateCarryForwardPolicy(
            LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions) {

        Optional<LtcPolicyRule> ruleOpt = resolveMandatoryRule(
                LtcRuleType.CARRY_FORWARD, evaluationDate, reasonCodes, explanations, ruleVersions);
        if (ruleOpt.isEmpty()) return null;
        LtcPolicyRule rule = ruleOpt.get();

        boolean automatic = extractBoolParam(rule, "automatic", true);
        boolean requiresHrAction = extractBoolParam(rule, "requires_hr_action", false);
        int permittedYears = extractIntParam(rule, "permitted_duration_calendar_years", 1);
        boolean createsAdditional = extractBoolParam(rule, "creates_additional_entitlement", false);

        reasonCodes.add(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        explanations.add("Ordinary LTC carry-forward is automatic per rule '" + rule.getRuleCode() + "' (Rule 10). No HR action required.");

        return new CarryForwardPolicyContext(
                true, automatic, requiresHrAction, permittedYears,
                rule.getRuleCode(), rule.getVersion(), createsAdditional);
    }

    /**
     * Checks active special dispensations (R4).
     * Single dispensation: informational explanation added; evaluation continues normally.
     * Multiple dispensations: adds SPECIAL_DISPENSATION_UNRESOLVED → caller routes to POLICY_UNRESOLVED.
     * No dispensations: no-op.
     */
    private void evaluateActiveDispensations(
            LocalDate evaluationDate,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations) {

        List<LtcSpecialDispensation> active = dispensationRepository.findActiveAsOf(evaluationDate);
        if (active.isEmpty()) {
            return;
        }
        if (active.size() == 1) {
            LtcSpecialDispensation d = active.get(0);
            // H4: effectType must be explicitly set on a single active dispensation
            if (d.getEffectType() == null) {
                reasonCodes.add(LtcEligibilityReasonCode.SPECIAL_DISPENSATION_UNRESOLVED);
                explanations.add("Active special dispensation '" + d.getTitle() + "' [" + d.getSchemeRef()
                        + "] has no typed effect_type. Cannot determine policy impact — failing closed.");
                return;
            }
            explanations.add("Active special dispensation applies: '" + d.getTitle()
                    + "' [" + d.getSchemeRef() + "] effective " + d.getEffectiveFrom()
                    + " to " + d.getEffectiveTo() + ". Effect type: " + d.getEffectType()
                    + ". Detail: " + d.getRuleEffect());
            return;
        }
        // Multiple active dispensations — indeterminate precedence, fail closed
        reasonCodes.add(LtcEligibilityReasonCode.SPECIAL_DISPENSATION_UNRESOLVED);
        StringBuilder sb = new StringBuilder("Multiple active special dispensations conflict on ")
                .append(evaluationDate).append(": ");
        for (int i = 0; i < active.size(); i++) {
            if (i > 0) sb.append("; ");
            sb.append('\'').append(active.get(i).getTitle()).append("' [").append(active.get(i).getSchemeRef()).append(']');
        }
        sb.append(". No deterministic precedence — failing closed.");
        explanations.add(sb.toString());
    }

    private LtcEligibilityResult persist(
            Employee employee, LocalDate evaluationDate, ZonedDateTime evaluatedAt,
            Long requestedBy, LtcEligibilityDecision decision,
            List<LtcEligibilityReasonCode> reasonCodes,
            List<String> explanations,
            List<RuleVersionRef> ruleVersions,
            List<String> prerequisites,
            String resolvedHomeTown,
            LtcHomeTownSource homeTownSource,
            LtcBlockContext blockContext,
            CarryForwardPolicyContext carryForwardPolicy) {

        LtcEligibilityEvaluation log = new LtcEligibilityEvaluation();
        log.setEmployee(employee);
        log.setEvaluatedAt(evaluatedAt.toInstant());
        log.setEvaluationDate(evaluationDate);
        log.setDecision(decision);
        log.setRequestedBy(requestedBy);
        log.setResolvedHomeTown(resolvedHomeTown);
        log.setHomeTownSource(homeTownSource);

        try {
            log.setReasonCodes(objectMapper.writeValueAsString(reasonCodes.stream().map(Enum::name).toList()));
            log.setExplanations(objectMapper.writeValueAsString(explanations));
            log.setRuleVersions(objectMapper.writeValueAsString(ruleVersions));
            log.setPrerequisites(objectMapper.writeValueAsString(prerequisites));
        } catch (Exception e) {
            log.setReasonCodes("[]");
            log.setExplanations("[]");
            log.setRuleVersions("[]");
            log.setPrerequisites("[]");
        }
        evaluationRepository.save(log);

        return new LtcEligibilityResult(
                employee.getId(), evaluationDate, decision,
                List.copyOf(reasonCodes), List.copyOf(explanations),
                List.copyOf(ruleVersions), List.copyOf(prerequisites),
                evaluatedAt, resolvedHomeTown, homeTownSource, blockContext, carryForwardPolicy);
    }

    private int extractIntParam(LtcPolicyRule rule, String key, int defaultValue) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> params = objectMapper.readValue(rule.getParameters(), Map.class);
            Object val = params.get(key);
            if (val instanceof Number n) return n.intValue();
            return defaultValue;
        } catch (Exception e) {
            return defaultValue;
        }
    }

    @SuppressWarnings("unchecked")
    private List<Integer> extractIntListParam(LtcPolicyRule rule, String key) {
        try {
            Map<String, Object> params = objectMapper.readValue(rule.getParameters(), Map.class);
            Object val = params.get(key);
            if (val instanceof List<?> list) {
                return list.stream().map(o -> ((Number) o).intValue()).toList();
            }
            return List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    private boolean extractBoolParam(LtcPolicyRule rule, String key, boolean defaultValue) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> params = objectMapper.readValue(rule.getParameters(), Map.class);
            Object val = params.get(key);
            if (val instanceof Boolean b) return b;
            if (val != null) return Boolean.parseBoolean(val.toString());
            return defaultValue;
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private String extractStringParam(LtcPolicyRule rule, String key, String defaultValue) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> params = objectMapper.readValue(rule.getParameters(), Map.class);
            Object val = params.get(key);
            return val != null ? val.toString() : defaultValue;
        } catch (Exception e) {
            return defaultValue;
        }
    }

    /**
     * Computes the earliest date from which an employee may APPLY for LTC (3 calendar months before journey).
     * Returns the application-open date for a journey planned on journeyDate.
     * This exposes the policy parameter for LTC-2/LTC-3 to consume; it does NOT create an application.
     */
    public LocalDate computeAdvanceWindowOpenDate(LocalDate journeyDate, LocalDate evaluationDate) {
        List<LtcPolicyRule> rules = ruleRepository.findEffectiveByType(LtcRuleType.ADVANCE_WINDOW, evaluationDate);
        if (rules.isEmpty()) {
            return journeyDate; // conservative: no window available
        }
        int months = extractIntParam(rules.get(0), "advance_months", 3);
        return journeyDate.minusMonths(months);
    }

    /**
     * Generic Home Town metropolitan-area classification result.
     * excluded=true means Home Town LTC must not be generated/used for this employee's
     * resolved Home Town; metroAreaCode/Name are the matched classification (null if no
     * locality master match); ruleCode is the HOME_TOWN_METRO_EXCLUSION rule that excluded it
     * (null when not excluded).
     */
    public record HomeTownMetroClassification(
            boolean excluded, String metroAreaCode, String metroAreaName, String ruleCode) {
        public static final HomeTownMetroClassification NOT_EXCLUDED =
                new HomeTownMetroClassification(false, null, null, null);
    }

    /**
     * Classifies a resolved Home Town against the generic metropolitan-area locality master
     * and the (optional, supplementary) HOME_TOWN_METRO_EXCLUSION policy rule.
     *
     * <p>This is NOT a fail-closed/mandatory rule: if no locality match or no exclusion rule is
     * configured, the result is simply "not excluded" — the generic mechanism has no effect
     * until an authorised policy admin loads locality master data and an exclusion rule.
     * Never performs runtime geocoding; matches only against ltc_metro_area_localities.
     */
    @Transactional(readOnly = true)
    public HomeTownMetroClassification classifyHomeTownMetro(String resolvedHomeTown, LocalDate evaluationDate) {
        if (resolvedHomeTown == null || resolvedHomeTown.isBlank()) {
            return HomeTownMetroClassification.NOT_EXCLUDED;
        }
        String normalized = LtcMetroAreaLocality.normalize(resolvedHomeTown);
        LtcMetroAreaLocality match = metroAreaLocalityRepository.findAll().stream()
                .filter(loc -> normalized.contains(loc.getLocalityNormalized()))
                .findFirst()
                .orElse(null);
        if (match == null) {
            return HomeTownMetroClassification.NOT_EXCLUDED;
        }

        List<LtcPolicyRule> rules = ruleRepository.findEffectiveByType(
                LtcRuleType.HOME_TOWN_METRO_EXCLUSION, evaluationDate);
        if (rules.isEmpty()) {
            return new HomeTownMetroClassification(false, match.getMetroAreaCode(), match.getMetroAreaName(), null);
        }
        LtcPolicyRule rule = rules.get(0);
        List<String> excludedCodes = extractStringListParam(rule, "excluded_metro_area_codes");
        boolean excluded = excludedCodes.contains(match.getMetroAreaCode());
        return new HomeTownMetroClassification(
                excluded, match.getMetroAreaCode(), match.getMetroAreaName(),
                excluded ? rule.getRuleCode() : null);
    }

    @SuppressWarnings("unchecked")
    private List<String> extractStringListParam(LtcPolicyRule rule, String key) {
        try {
            Map<String, Object> params = objectMapper.readValue(rule.getParameters(), Map.class);
            Object val = params.get(key);
            if (val instanceof List<?> list) {
                return list.stream().map(String::valueOf).toList();
            }
            return List.of();
        } catch (Exception e) {
            return List.of();
        }
    }
}
