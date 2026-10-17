package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.service.LeavePolicyRepository.EvidenceRequirement;
import in.gov.jci.hrms.service.LeavePolicyRepository.Rule;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The JCI Leave Policy engine (docs/leave_policy.pdf): evaluates every DB-configured category rule (V118) for an application. Eligibility, service, age,
 * children, spell / annual / career limits, occurrence limits, advance notice, event windows, evidence, combination, accounting mode and pay consequence are
 * all decided here on the backend; the frontend only displays the result. Every violation carries a stable reason code ("CODE: message").
 * Categories without a rule keep their previously accepted behaviour untouched.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = BusinessRuleViolationException.class)
public class LeavePolicyService {
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final BigDecimal HALF = new BigDecimal("0.5");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** A policy rule violation with a stable machine-readable code (the message is "CODE: text"). */
    public static class PolicyViolation extends BusinessRuleViolationException {
        private final String code;
        private final Map<String, Object> facts;
        public PolicyViolation(String code, String message) { this(code, message, Map.of()); }
        public PolicyViolation(String code, String message, Map<String, Object> facts) { super(code + ": " + message); this.code = code; this.facts = facts; }
        public String code() { return code; }
        /** The figures the rule used (superannuation date, completed months, ceiling ...) - business facts, never internal identifiers. */
        public Map<String, Object> facts() { return facts; }
    }

    /** What the policy decided for one application. {@code rule == null} = the category has no policy rule (legacy behaviour). */
    public record Outcome(Rule rule, String accountingMode, String payConsequence, boolean payrollIntegrationPending, String authorityRoleCode, boolean authorityConfirmed,
                          boolean requiresPersonnelClearance, boolean serviceBookEvent, boolean fitnessCertificateRequired, boolean countsForIncrement, boolean abroadVisit,
                          List<String> warnings, Map<String, Object> snapshot) {
        public static Outcome none() { return new Outcome(null, "BALANCE", null, false, null, true, false, false, false, true, false, List.of(), Map.of()); }
        public boolean hasRule() { return rule != null; }
    }

    private final LeavePolicyRepository repo;

    public LeavePolicyService(LeavePolicyRepository repo) { this.repo = repo; }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Evaluation
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    /**
     * @param days      the server-computed debitable days of the application
     * @param forcedRuleId when set, the rule snapshotted at creation is used (a later policy change never reinterprets an existing application)
     * @param atSubmission true when the check is made as the application is submitted (advance-notice rules use today's date)
     */
    public Outcome evaluate(Employee employee, LeaveType type, LocalDate start, LocalDate end, BigDecimal days, Map<String, Object> details, Long excludeApplicationId,
                            LocalDate today, boolean atSubmission, Long forcedRuleId) {
        Map<String, Object> d = details == null ? Map.of() : details;
        List<String> warnings = new ArrayList<>();
        Map<String, Object> facts = new LinkedHashMap<>();
        if (forcedRuleId == null && !type.isActive()) {
            throw new PolicyViolation("LEAVE_TYPE_NOT_AVAILABLE", type.getName() + " is not available for new applications");
        }
        boolean abroad = flag(d, "abroadVisit");
        Rule rule = forcedRuleId != null ? repo.findRule(forcedRuleId).orElseThrow(() -> new PolicyViolation("POLICY_RULE_NOT_FOUND", "The policy rule that governed this application no longer exists"))
                : selectRule(employee, type, start);
        if (abroad) validateAbroadVisit(employee, d, start);
        if (rule == null) {
            Outcome base = Outcome.none();
            if (!abroad) return base;
            return new Outcome(null, base.accountingMode(), null, false, "MANAGING_DIRECTOR", true, true, false, false, true, true, warnings, snapshotOf(null, type, days, "BALANCE", null, warnings, d, abroad, Map.of()));
        }

        checkGender(employee, rule);
        checkService(employee, rule, start);
        checkAge(employee, rule, start);
        if (rule.noSuspensionOrProceedings() && (repo.underSuspension(employee.getId()) || repo.hasOpenDisciplinaryProceedings(employee.getId()))) {
            throw new PolicyViolation("SUSPENSION_OR_PROCEEDINGS_PENDING", type.getName() + " is not admissible while the employee is under suspension or disciplinary proceedings");
        }
        checkNoBalance(employee, rule, start);
        checkProbation(employee, rule, d);
        checkSpell(rule, start, end, days, d, warnings);
        checkUsageLimits(employee, type, rule, start, end, days, excludeApplicationId);
        if (atSubmission) checkAdvanceNotice(rule, start, today, d);
        LocalDate event = checkEventWindow(rule, start, end, d);
        checkChildren(employee, rule, start, event, d, type, excludeApplicationId);
        checkStaffLevel(employee, rule);
        checkCategorySpecific(employee, type, rule, start, end, days, d, excludeApplicationId, event, warnings, facts);

        boolean pending = "PAY_TREATMENT_UNCONFIRMED".equals(rule.payConsequence()) || "HALF_PAY".equals(rule.payConsequence());
        String authority = abroad ? "MANAGING_DIRECTOR" : rule.authorityRoleCode();
        boolean incrementCounts = rule.countsForIncrement() || incrementCountingPurpose(rule, d);
        Outcome out = new Outcome(rule, rule.accountingMode(), rule.payConsequence(), pending, authority, rule.authorityConfirmed(), rule.requiresPersonnelClearance() || abroad,
                rule.serviceBookEvent(), rule.fitnessCertificateRequired(), incrementCounts, abroad, List.copyOf(warnings),
                snapshotOf(rule, type, days, rule.accountingMode(), rule.payConsequence(), warnings, d, abroad, facts));
        return out;
    }

    private Rule selectRule(Employee e, LeaveType type, LocalDate start) { return selectRule(e, type.getId(), type.getName(), start); }

    private Rule selectRule(Employee e, long typeId, String typeName, LocalDate start) {
        List<Rule> rules = repo.effectiveRules(typeId, start);
        if (rules.isEmpty()) return null;
        var facts = repo.categoryFacts(e.getId());
        String cat = facts.map(LeavePolicyRepository.CategoryFacts::category).orElse(null);
        if (cat != null) {
            Rule exact = rules.stream().filter(r -> cat.equals(r.employmentCategory())).findFirst().orElse(null);
            if (exact != null) return exact;
            Rule any = rules.stream().filter(r -> r.employmentCategory() == null).findFirst().orElse(null);
            if (any != null) return any;
            throw new PolicyViolation("LEAVE_NOT_APPLICABLE_TO_CATEGORY", typeName + " is not applicable to " + cat + " employees under the leave policy");
        }
        // employee without a recorded employment category: legacy (unclassified) employees are treated as REGULAR for the accepted categories only
        Rule legacy = rules.stream().filter(r -> !r.strictCategory() && ("REGULAR".equals(r.employmentCategory()) || r.employmentCategory() == null)).findFirst().orElse(null);
        if (legacy != null) return legacy;
        throw new PolicyViolation("EMPLOYMENT_CATEGORY_NOT_CONFIGURED", "The employee has no employment category recorded; " + typeName + " cannot be applied for");
    }

    // ---- individual dimensions -------------------------------------------------------------------------------------------------------------------

    private void checkGender(Employee e, Rule r) {
        if (r.genderRequired() == null) return;
        if (e.getGender() == null || !e.getGender().name().equals(r.genderRequired())) {
            throw new PolicyViolation("GENDER_NOT_ELIGIBLE", "This leave is admissible to " + r.genderRequired().toLowerCase() + " staff only (" + r.sourceClause() + ")");
        }
    }

    private void checkService(Employee e, Rule r, LocalDate start) {
        if (r.minServiceMonths() == null) return;
        if (e.getDateOfJoining() == null) throw new PolicyViolation("DATE_OF_JOINING_NOT_RECORDED", "Qualifying service cannot be determined without the date of joining");
        if (e.getDateOfJoining().plusMonths(r.minServiceMonths()).isAfter(start)) {
            throw new PolicyViolation("INSUFFICIENT_SERVICE", "A qualifying service of " + r.minServiceMonths() / 12.0 + " years is required (qualifying date "
                    + e.getDateOfJoining().plusMonths(r.minServiceMonths()) + ")");
        }
    }

    private void checkAge(Employee e, Rule r, LocalDate start) {
        if (r.maxAgeYears() == null) return;
        if (e.getDateOfBirth() == null) throw new PolicyViolation("DATE_OF_BIRTH_NOT_RECORDED", "The age limit cannot be checked without the date of birth");
        if (Period.between(e.getDateOfBirth(), start).getYears() > r.maxAgeYears()) {
            throw new PolicyViolation("AGE_LIMIT_EXCEEDED", "The employee must not be more than " + r.maxAgeYears() + " years of age");
        }
    }

    private void checkNoBalance(Employee e, Rule r, LocalDate start) {
        if (r.requiresNoBalanceOf() == null) return;
        if (repo.latestAvailable(e.getId(), r.requiresNoBalanceOf()).signum() > 0) {
            throw new PolicyViolation(r.requiresNoBalanceOf() + "_BALANCE_AVAILABLE", "This leave is admissible only when there is no " + r.requiresNoBalanceOf() + " at credit");
        }
    }

    private void checkProbation(Employee e, Rule r, Map<String, Object> d) {
        if (e.getStatus() != EmployeeStatus.ON_PROBATION || !extraBool(r, "probationRequiresExtremeSituation")) return;
        if (!flag(d, "extremeSituation")) {
            throw new PolicyViolation("NOT_ADMISSIBLE_DURING_PROBATION", "Not ordinarily granted during probation except in an extreme situation accepted by the sanctioning authority");
        }
    }

    private void checkSpell(Rule r, LocalDate start, LocalDate end, BigDecimal days, Map<String, Object> d, List<String> warnings) {
        if (r.minSpellDays() != null && days.compareTo(BigDecimal.valueOf(r.minSpellDays())) < 0) {
            throw new PolicyViolation("SPELL_BELOW_MINIMUM", "A spell of at least " + r.minSpellDays() + " days is required");
        }
        long calendar = ChronoUnit.DAYS.between(start, end) + 1;
        if (r.maxSpellDays() != null && days.compareTo(BigDecimal.valueOf(r.maxSpellDays())) > 0) {
            if (r.maxSpellExceptionAllowed() && text(d, "specialCircumstances") != null) {
                warnings.add("Exceeds the " + r.maxSpellDays() + "-day spell limit under stated special circumstances - for the sanctioning authority's decision");
            } else {
                throw new PolicyViolation("SPELL_EXCEEDS_MAXIMUM", "At most " + r.maxSpellDays() + " days may be granted at a time (" + r.sourceClause() + ")");
            }
        }
        if (r.minSpellMonths() != null && end.isBefore(start.plusMonths(r.minSpellMonths()).minusDays(1))) {
            throw new PolicyViolation("SPELL_BELOW_MINIMUM", "A spell of at least " + r.minSpellMonths() + " months is required");
        }
        Integer maxMonths = r.maxSpellMonths();
        if (maxMonths != null && extraInt(r, "phdMaxSpellMonths") != null && flag(d, "phd")) maxMonths = extraInt(r, "phdMaxSpellMonths");
        if (maxMonths != null && end.isAfter(start.plusMonths(maxMonths).minusDays(1))) {
            throw new PolicyViolation("SPELL_EXCEEDS_MAXIMUM", "At most " + maxMonths + " months may be granted (" + r.sourceClause() + ")");
        }
        if (calendar > 366L * 5) throw new PolicyViolation("SPELL_EXCEEDS_MAXIMUM", "No leave of any kind may exceed five continuous years");
    }

    private void checkUsageLimits(Employee e, LeaveType type, Rule r, LocalDate start, LocalDate end, BigDecimal days, Long exclude) {
        if (r.annualLimitDays() != null) {
            BigDecimal used = repo.sumDays(e.getId(), type.getId(), LocalDate.of(start.getYear(), 1, 1), LocalDate.of(start.getYear(), 12, 31), exclude);
            if (used.add(days).compareTo(r.annualLimitDays()) > 0) {
                throw new PolicyViolation("ANNUAL_LIMIT_EXCEEDED", "At most " + r.annualLimitDays().stripTrailingZeros().toPlainString() + " days may be granted in a calendar year (already used/pending " + used.stripTrailingZeros().toPlainString() + ")");
            }
        }
        if (r.careerLimitDays() != null) {
            BigDecimal used = "EOL".equals(type.getCode()) && extraBool(r, "chainIntervenedSpells")
                    ? chainedDays(e.getId(), type.getId(), start, end, exclude)
                    : repo.sumDays(e.getId(), type.getId(), LocalDate.of(1900, 1, 1), LocalDate.of(2999, 12, 31), exclude).add(days);
            if (used.compareTo(r.careerLimitDays()) > 0) {
                throw new PolicyViolation("CAREER_LIMIT_EXCEEDED", "At most " + r.careerLimitDays().stripTrailingZeros().toPlainString() + " days may be granted in the entire service (" + used.stripTrailingZeros().toPlainString() + " would result)");
            }
        }
        if (r.maxSpellsPerYear() != null) {
            long spells = repo.spells(e.getId(), type.getId(), exclude).stream().filter(s -> s.start().getYear() == start.getYear()).count() + 1;
            if (spells > r.maxSpellsPerYear()) throw new PolicyViolation("SPELL_COUNT_EXCEEDED", "At most " + r.maxSpellsPerYear() + " spells may be granted in a calendar year");
        }
        if (r.maxSpellsCareer() != null) {
            long spells = repo.spells(e.getId(), type.getId(), exclude).size() + 1;
            if (spells > r.maxSpellsCareer()) throw new PolicyViolation("SPELL_COUNT_EXCEEDED", "At most " + r.maxSpellsCareer() + " spells may be granted in the entire service");
        }
    }

    /** Extraordinary Leave: two spells intervened only by other leave are ONE continuous spell for applying the limit (Policy 4.2.5(b)(ix)). */
    private BigDecimal chainedDays(long employeeId, long typeId, LocalDate start, LocalDate end, Long exclude) {
        List<LocalDate[]> spells = new ArrayList<>();
        repo.spells(employeeId, typeId, exclude).forEach(s -> spells.add(new LocalDate[]{s.start(), s.end()}));
        spells.add(new LocalDate[]{start, end});
        spells.sort((a, b) -> a[0].compareTo(b[0]));
        long total = 0; LocalDate cs = null, ce = null;
        for (LocalDate[] s : spells) {
            if (cs == null) { cs = s[0]; ce = s[1]; continue; }
            boolean contiguous = !s[0].isAfter(ce.plusDays(1));
            boolean chained = contiguous || repo.coveredByOtherApprovedLeave(employeeId, typeId, ce.plusDays(1), s[0].minusDays(1));
            if (chained) { if (s[1].isAfter(ce)) ce = s[1]; }
            else { total += ChronoUnit.DAYS.between(cs, ce) + 1; cs = s[0]; ce = s[1]; }
        }
        if (cs != null) total += ChronoUnit.DAYS.between(cs, ce) + 1;
        return BigDecimal.valueOf(total);
    }

    private void checkAdvanceNotice(Rule r, LocalDate start, LocalDate today, Map<String, Object> d) {
        if (r.minAdvanceDays() == null) return;
        if (r.advanceWaiverFlag() != null && flag(d, r.advanceWaiverFlag())) return;
        if (ChronoUnit.DAYS.between(today, start) < r.minAdvanceDays()) {
            throw new PolicyViolation("INSUFFICIENT_ADVANCE_NOTICE", "The application must be submitted at least " + r.minAdvanceDays() + " days in advance except in an extreme situation (hospitalisation / serious illness of the child)");
        }
    }

    private LocalDate checkEventWindow(Rule r, LocalDate start, LocalDate end, Map<String, Object> d) {
        if (r.eventDateField() == null) return null;
        LocalDate event = date(d, r.eventDateField());
        if (event == null) throw new PolicyViolation("EVENT_DATE_REQUIRED", "The date of " + r.eventDateField().replace("Date", "").toLowerCase() + " (" + r.eventDateField() + ") is required");
        LocalDate from = event.minusDays(r.windowBeforeEventDays() == null ? 0 : r.windowBeforeEventDays());
        LocalDate to = null;
        if (r.windowAfterEventMonths() != null) to = event.plusMonths(r.windowAfterEventMonths());
        if (r.windowAfterEventDays() != null) { LocalDate byDays = event.plusDays(r.windowAfterEventDays()); to = to == null || byDays.isBefore(to) ? byDays : to; }
        if (start.isBefore(from) || (to != null && end.isAfter(to))) {
            throw new PolicyViolation("OUTSIDE_EVENT_WINDOW", "The leave must fall between " + from + (to == null ? " and later" : " and " + to) + " (" + r.sourceClause() + ")");
        }
        return event;
    }

    private void checkChildren(Employee e, Rule r, LocalDate start, LocalDate event, Map<String, Object> d, LeaveType type, Long exclude) {
        var children = repo.children(e.getId());
        if (r.maxChildrenBeforeEvent() != null) {
            LocalDate ref = event != null ? event : (date(d, "deliveryDate") != null ? date(d, "deliveryDate") : start);   // the newborn is never an "existing" child
            long prior = children.stream().filter(c -> c.dateOfBirth() == null || c.dateOfBirth().isBefore(ref)).count();
            if (prior > r.maxChildrenBeforeEvent()) {
                throw new PolicyViolation("CHILDREN_LIMIT_EXCEEDED", "Admissible for the first two surviving children only; " + prior + " children are recorded before this event (" + r.sourceClause() + ")");
            }
        }
        if (r.childMaxAgeMonthsAtEvent() != null) {
            LocalDate dob = date(d, "childDateOfBirth");
            if (dob == null) throw new PolicyViolation("CHILD_DATE_OF_BIRTH_REQUIRED", "The date of birth of the adopted child is required");
            if (event != null && !dob.plusMonths(r.childMaxAgeMonthsAtEvent()).isAfter(event)) {
                throw new PolicyViolation("CHILD_AGE_LIMIT", "The adopted child must be below " + r.childMaxAgeMonthsAtEvent() / 12 + " year(s) of age on the date of adoption");
            }
        }
        if (r.childMaxAgeYears() != null) {
            Long childId = num(d, "childDependentId");
            var child = childId == null ? null : children.stream().filter(c -> c.id() == childId).findFirst().orElse(null);
            if (child == null) throw new PolicyViolation("CHILD_NOT_RECORDED", "Select the child (from the recorded family details) for whom the leave is taken");
            if (child.dateOfBirth() == null || !child.dateOfBirth().plusYears(r.childMaxAgeYears()).isAfter(start)) {
                throw new PolicyViolation("CHILD_AGE_LIMIT", "Not admissible if the child is " + r.childMaxAgeYears() + " years of age or older");
            }
            Integer maxChildren = extraInt(r, "maxChildren");
            if (maxChildren != null) {
                Set<String> distinct = new HashSet<>(repo.distinctDetailValues(e.getId(), type.getId(), "childDependentId", exclude));
                distinct.add(String.valueOf(childId));
                if (distinct.size() > maxChildren) throw new PolicyViolation("CHILD_LIMIT_EXCEEDED", "Child Care Leave can be taken for up to " + maxChildren + " children only");
            }
        }
    }

    // ---- category-specific provisions ------------------------------------------------------------------------------------------------------------

    private void checkCategorySpecific(Employee e, LeaveType type, Rule r, LocalDate start, LocalDate end, BigDecimal days, Map<String, Object> d, Long exclude, LocalDate event, List<String> warnings, Map<String, Object> facts) {
        switch (type.getCode()) {
            case "SCL" -> checkSpecialCasual(e, type, r, start, end, days, d, exclude);
            case "LND" -> {
                if (!flag(d, "medicalGrounds")) throw new PolicyViolation("LND_MEDICAL_GROUNDS_REQUIRED", "Leave Not Due may be granted only on medical grounds");
                if (repo.preparatoryToRetirementElOverlaps(e.getId(), start, end)) throw new PolicyViolation("LND_NOT_WITH_PREPARATORY_LEAVE", "Leave Not Due cannot be granted in the case of leave preparatory to retirement");
                if (flag(d, "continuationOfMaternityOrAdoption") && (e.getGender() == null || !"FEMALE".equals(e.getGender().name()))) {
                    throw new PolicyViolation("GENDER_NOT_ELIGIBLE", "The maternity / adoption continuation exemption applies to female staff only");
                }
                checkLeaveNotDue(e, r, start, end, days, d, warnings, facts);
            }
            case "EOL" -> checkExtraordinary(e, r, start, end, days, d);
            case "EDUCATIONAL" -> {
                if (!flag(d, "connectedWithDuties")) throw new PolicyViolation("COURSE_NOT_CONNECTED_WITH_DUTIES", "The course must have a direct and close connection with the sphere of the employee's duties");
                if (text(d, "course") == null || text(d, "institution") == null) throw new PolicyViolation("COURSE_DETAILS_REQUIRED", "Course and institution are required");
                if (flag(d, "studyAbroad") && flag(d, "sameFacilityInIndia")) throw new PolicyViolation("SAME_FACILITY_AVAILABLE_IN_INDIA", "Educational leave is not applicable for studies out of India if the same facility exists in India");
                if (e.getDateOfBirth() == null) throw new PolicyViolation("DATE_OF_BIRTH_NOT_RECORDED", "The residual service before retirement cannot be determined without the date of birth");
                LocalDate superannuation = LeaveSuperannuation.dateOf(e.getDateOfBirth());
                facts.put("superannuationDate", superannuation); facts.put("courseEndDate", end);
                if (LeaveSuperannuation.residualServiceBelowThreeYears(e.getDateOfBirth(), end)) {
                    throw new PolicyViolation("EDUCATIONAL_RESIDUAL_SERVICE_BELOW_3_YEARS",
                            "Validation Failed: Applicant has less than 3 years of residual service prior to retirement at 58 years (Clause 6.3(b)).", facts);
                }
            }
            case "COMP_CL" -> checkCompensatory(e, type, r, start, end, days, d, exclude, event);
            case "MEDICAL", "CONTRACT_LEAVE", "OUTSOURCED_LEAVE", "CASUAL_EMP_LEAVE" -> { /* entitlement handled by the balance provisioner */ }
            case "EL" -> { if (flag(d, "preparatoryToRetirement") && days.compareTo(new BigDecimal("300")) > 0) throw new PolicyViolation("SPELL_EXCEEDS_MAXIMUM", "Leave preparatory to retirement may be taken up to 300 days at a time"); }
            default -> { }
        }
    }

    private void checkExtraordinary(Employee e, Rule r, LocalDate start, LocalDate end, BigDecimal days, Map<String, Object> d) {
        String purpose = text(d, "purpose");
        if (purpose == null || !extraList(r, "purposes").contains(purpose)) throw new PolicyViolation("EOL_PURPOSE_REQUIRED", "Select the purpose for which Extraordinary Leave is sought");
        if (repo.inVoluntaryRetirementNotice(e.getId(), start)) throw new PolicyViolation("EOL_NOT_DURING_VR_NOTICE", "Extraordinary Leave cannot be availed concurrently during the notice period of voluntary retirement");
        if (extraList(r, "noOtherLeaveOrWritingPurposes").contains(purpose) && !flag(d, "appliedInWriting")
                && (repo.latestAvailable(e.getId(), "EL").signum() > 0 || repo.latestAvailable(e.getId(), "HPL").signum() > 0)) {
            throw new PolicyViolation("EOL_OTHER_LEAVE_ADMISSIBLE", "Extraordinary Leave is granted when no other kind of leave is admissible, or when the staff has specifically applied for it in writing (4.2.5(b)(i))");
        }
        Map<String, Object> q = extraMap(r, "qualifyingPurposes").get(purpose) instanceof Map<?, ?> m ? castMap(m) : null;
        if (q != null) {
            Integer minService = q.get("minServiceMonths") instanceof Number n ? n.intValue() : null;
            if (minService != null && (e.getDateOfJoining() == null || e.getDateOfJoining().plusMonths(minService).isAfter(start))) {
                throw new PolicyViolation("INSUFFICIENT_SERVICE", "Extraordinary Leave without pay and allowances for this purpose needs a qualifying minimum service of " + minService / 12 + " years");
            }
            Integer minMonths = q.get("minSpellMonths") instanceof Number n ? n.intValue() : null;
            if (minMonths != null && end.isBefore(start.plusMonths(minMonths).minusDays(1))) throw new PolicyViolation("SPELL_BELOW_MINIMUM", "A spell of at least " + minMonths + " months is required for this purpose");
            Integer maxDays = q.get("maxSpellDays") instanceof Number n ? n.intValue() : null;
            if (maxDays != null && days.compareTo(BigDecimal.valueOf(maxDays)) > 0) throw new PolicyViolation("SPELL_EXCEEDS_MAXIMUM", "At most " + maxDays + " days for this purpose");
        }
    }

    private boolean incrementCountingPurpose(Rule r, Map<String, Object> d) {
        String purpose = text(d, "purpose");
        return purpose != null && extraList(r, "incrementCountingPurposes").contains(purpose);
    }

    /** Casual Compensatory Leave (Policy 12): "staff level" = non-executive - authoritative grade-scale cadre STAFF; never inferred from salary. */
    private void checkStaffLevel(Employee e, Rule r) {
        if (!extraBool(r, "staffLevelOnly")) return;
        String cadre = repo.gradeCadre(e.getId()).orElseThrow(() -> new PolicyViolation("CADRE_NOT_DETERMINABLE", "The employee's grade-scale cadre is not recorded in PIMS; staff-level eligibility cannot be established"));
        if (!"STAFF".equals(cadre)) throw new PolicyViolation("NOT_STAFF_LEVEL", "Casual Compensatory Leave is for staff-level (non-executive) employees only");
    }

    /** Leave Not Due: temporary staff branch and the future-HPL ceiling. */
    private void checkLeaveNotDue(Employee e, Rule r, LocalDate start, LocalDate end, BigDecimal days, Map<String, Object> d, List<String> warnings, Map<String, Object> facts) {
        Map<String, Object> temp = extraMap(r, "temporaryStaff");
        if (!temp.isEmpty() && e.getStatus() == EmployeeStatus.ON_PROBATION) {
            // temporary staff = regular recruit still on probation (PIMS status ON_PROBATION); confirmation moves the status on. Contractual / outsourced never reach this rule (category REGULAR only).
            Integer minMonths = temp.get("minServiceMonths") instanceof Number n ? n.intValue() : null;
            if (minMonths != null && (e.getDateOfJoining() == null || e.getDateOfJoining().plusMonths(minMonths).isAfter(start))) {
                throw new PolicyViolation("LND_TEMPORARY_STAFF_SERVICE_INSUFFICIENT", "Temporary staff need at least " + minMonths / 12 + " year of continuous service for Leave Not Due");
            }
            Object allowed = temp.get("illnesses");
            String illness = text(d, "illness");
            if (illness == null || !(allowed instanceof List<?> l && l.contains(illness))) {
                throw new PolicyViolation("LND_TEMPORARY_STAFF_ILLNESS_REQUIRED", "Temporary staff may be granted Leave Not Due for TB, leprosy, cancer, mental illness or a disease that requires prolonged treatment");
            }
            warnings.add("Temporary staff: the sanctioning authority must be satisfied that the post is likely to last until the staff returns and that there is a reasonable prospect of return");
        }
        if (!extraBool(r, "futureHplCeiling")) return;
        if (e.getDateOfBirth() == null) throw new PolicyViolation("DATE_OF_BIRTH_NOT_RECORDED", "The Leave Not Due ceiling cannot be determined without the date of birth");
        LeaveSuperannuation.LndCeiling c = LeaveSuperannuation.lndCeiling(e.getDateOfBirth(), end.plusDays(1));
        facts.put("superannuationDate", c.superannuationDate()); facts.put("returnFromLeaveDate", c.returnFromLeaveDate());
        facts.put("completedMonthsToSuperannuation", c.completedMonthsToSuperannuation()); facts.put("futureHplAccruable", c.futureHplAccruable());
        facts.put("maxAdmissibleLnd", c.maxAdmissibleLnd()); facts.put("requestedDays", days); facts.put("eligible", days.compareTo(BigDecimal.valueOf(c.maxAdmissibleLnd())) <= 0);
        if (days.compareTo(BigDecimal.valueOf(c.maxAdmissibleLnd())) > 0) {
            throw new PolicyViolation("LND_EXCEEDS_FUTURE_HPL_ACCRUAL", "Leave Not Due of " + days.stripTrailingZeros().toPlainString() + " days exceeds the " + c.maxAdmissibleLnd()
                    + " days admissible (Half Pay Leave likely to be earned before superannuation on " + c.superannuationDate() + ": " + c.completedMonthsToSuperannuation() + " completed months x 5/3, capped at 360)", facts);
        }
    }

    /** Special Casual Leave ground rules (confirmed values live in the rule's extra_params.groundRules). */
    private void checkSpecialCasual(Employee e, LeaveType type, Rule r, LocalDate start, LocalDate end, BigDecimal days, Map<String, Object> d, Long exclude) {
        String ground = text(d, "ground");
        if (ground == null || !extraList(r, "grounds").contains(ground)) throw new PolicyViolation("SCL_GROUND_REQUIRED", "Select one of the grounds listed in the leave policy for Special Casual Leave");
        Map<String, Object> gr = extraMap(r, "groundRules").get(ground) instanceof Map<?, ?> m ? castMap(m) : Map.of();
        switch (ground) {
            case "FAMILY_PLANNING" -> {
                String procedure = text(d, "procedure");
                Map<String, Object> procs = gr.get("procedures") instanceof Map<?, ?> m ? castMap(m) : Map.of();
                if (procedure == null || !(procs.get(procedure) instanceof Map<?, ?>)) throw new PolicyViolation("SCL_PROCEDURE_REQUIRED", "Select the family-planning procedure (vasectomy, tubectomy or laparoscopy)");
                Map<String, Object> p = castMap((Map<?, ?>) procs.get(procedure));
                if (p.get("maxWorkingDays") instanceof Number std) {
                    int limit = flag(d, "medicalExtension") && p.get("extendedMaxWorkingDays") instanceof Number ext ? ext.intValue() : std.intValue();
                    long working = workingDays(start, end);
                    if (working > limit) throw new PolicyViolation("SCL_LIMIT_EXCEEDED", "Vasectomy leave is up to " + std.intValue() + " working days (" + p.get("extendedMaxWorkingDays") + " with medical grounds): " + working + " requested");
                } else if (p.get("maxDays") instanceof Number maxDays && days.compareTo(BigDecimal.valueOf(maxDays.longValue())) > 0) {
                    throw new PolicyViolation("SCL_LIMIT_EXCEEDED", procedure.toLowerCase() + " leave is up to " + maxDays.intValue() + " days");
                }
            }
            case "SPORTS_EVENTS", "CULTURAL_ACTIVITIES" -> {
                String level = text(d, "representationLevel");
                if (level == null || !extraStrings(gr, "levels").contains(level)) throw new PolicyViolation("SCL_REPRESENTATION_LEVEL_REQUIRED", "State the level of representation (" + String.join(" / ", extraStrings(gr, "levels")) + ")");
                annualGround(e, type, ground, gr, start, days, exclude);
            }
            case "ELECTIONS" -> {
                LocalDate polling = date(d, "pollingDate");
                if (polling == null || !flag(d, "outsideStation")) throw new PolicyViolation("SCL_ELECTION_DETAILS_REQUIRED", "Give the polling day and confirm the franchise is exercised outside the station");
                if (!start.equals(polling) || !end.equals(polling)) throw new PolicyViolation("SCL_ELECTION_ONE_DAY", "Election leave is exactly one day - the polling day (" + polling + ")");
            }
            case "NATURAL_CALAMITIES_BANDHS" -> {
                LocalDate from = date(d, "shutdownFrom"), to = date(d, "shutdownTo");
                if (from == null || to == null) throw new PolicyViolation("SCL_SHUTDOWN_PERIOD_REQUIRED", "Give the period of the civil shutdown / blockade as notified");
                if (start.isBefore(from) || end.isAfter(to)) throw new PolicyViolation("SCL_EXCEEDS_SHUTDOWN_PERIOD", "The leave must lie within the notified shutdown period " + from + " to " + to);
            }
            case "DIFFERENTLY_ABLED_CG_EMPLOYEES" -> {
                String purpose = text(d, "purpose");
                if (purpose == null || !extraStrings(gr, "purposes").contains(purpose)) throw new PolicyViolation("SCL_PURPOSE_REQUIRED", "State the purpose (conference, specialised training or assistive fitting)");
                if (!repo.hasVerifiedPwbdCertificate(e.getId())) throw new PolicyViolation("DIFFERENTLY_ABLED_NOT_ESTABLISHED", "PIMS holds no verified PWBD certificate for the employee (there is no employee-level disability attribute)");
                annualGround(e, type, ground, gr, start, days, exclude);
            }
            default -> { }
        }
    }

    private void annualGround(Employee e, LeaveType type, String ground, Map<String, Object> gr, LocalDate start, BigDecimal days, Long exclude) {
        if (!(gr.get("annualMaxDays") instanceof Number max)) return;
        BigDecimal used = repo.sumDaysByDetail(e.getId(), type.getId(), "ground", ground, LocalDate.of(start.getYear(), 1, 1), LocalDate.of(start.getYear(), 12, 31), exclude);
        if (used.add(days).compareTo(BigDecimal.valueOf(max.longValue())) > 0) {
            throw new PolicyViolation("SCL_ANNUAL_LIMIT_EXCEEDED", "At most " + max.intValue() + " days a calendar year for this ground (already used or pending " + used.stripTrailingZeros().toPlainString() + ")");
        }
    }

    /** Working days = Monday to Friday, excluding gazetted holidays. */
    private long workingDays(LocalDate start, LocalDate end) {
        var holidays = repo.gazettedHolidays(start, end);
        long n = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (d.getDayOfWeek().getValue() <= 5 && !holidays.contains(d)) n++;
        }
        return n;
    }

    @SuppressWarnings("unchecked") private static List<String> extraStrings(Map<String, Object> m, String key) { return m.get(key) instanceof List<?> l ? (List<String>) l : List.of(); }

    private void checkCompensatory(Employee e, LeaveType type, Rule r, LocalDate start, LocalDate end, BigDecimal days, Map<String, Object> d, Long exclude, LocalDate event) {
        if (!start.equals(end)) throw new PolicyViolation("COMP_LEAVE_SINGLE_DAY", "Casual Compensatory Leave is taken for a single day against the day worked");
        var worked = repo.worked(e.getId(), event);
        Integer minMinutes = extraInt(r, "minWorkedMinutes");
        boolean offDay = worked.map(w -> "WEEKOFF".equals(w.detailStatus()) || "HOLIDAY".equals(w.detailStatus()) || "PRESENT_ON_OFF_DAY".equals(w.detailStatus())).orElse(false);
        if (worked.isEmpty() || worked.get().minutes() == null || minMinutes != null && worked.get().minutes() < minMinutes || !offDay) {
            throw new PolicyViolation("COMPENSATORY_WORK_NOT_RECORDED", "No work of at least " + (minMinutes == null ? 240 : minMinutes) / 60 + " hours on a weekly off / declared holiday is recorded for " + event);
        }
        if (extraBool(r, "oneDayPerWorkedDate") && repo.countByEventDate(e.getId(), type.getId(), "workedDate", event.toString(), exclude) > 0) {
            throw new PolicyViolation("WORKED_DATE_ALREADY_COMPENSATED", "Compensatory leave has already been applied for the work done on " + event);
        }
    }

    private void validateAbroadVisit(Employee e, Map<String, Object> d, LocalDate start) {
        if (text(d, "destinationCountry") == null) throw new PolicyViolation("ABROAD_DESTINATION_REQUIRED", "The country to be visited is required");
        for (String declaration : List.of("noCorporationExpenditure", "noForeignFinancialHelp", "noForeignHospitalityFcra", "undertakingNoForeignAssignment", "undertakingReturnOnExpiry")) {
            if (!flag(d, declaration)) throw new PolicyViolation("ABROAD_DECLARATION_REQUIRED", "The declaration '" + declaration + "' must be given for a private visit abroad");
        }
        if (repo.hasOpenDisciplinaryProceedings(e.getId()) || repo.underSuspension(e.getId())) {
            throw new PolicyViolation("ABROAD_VISIT_PROCEEDINGS_PENDING", "No vigilance case / disciplinary proceedings may be pending against the employee");
        }
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Eligibility view for the employee's Apply-for-Leave screen (backend decides; the UI only displays)
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    public record Field(String key, String label, String type, boolean required, List<String> options) { }
    public record CategoryView(long leaveTypeId, String code, String name, boolean applicable, String reasonCode, String message, String accountingMode, String payConsequence,
                               boolean payrollIntegrationPending, String entitlement, String limits, String usage, String sourceClause, String policyNote, boolean authorityConfirmed,
                               List<Field> fields, List<String> documents) { }

    /** Every active category with the static eligibility (category, gender, service, age) evaluated for the employee as of today. */
    public List<CategoryView> eligibility(Employee employee, LocalDate today) {
        List<CategoryView> out = new ArrayList<>();
        for (var t : repo.activeLeaveTypes()) {
            try {
                Rule rule = selectRule(employee, t.id(), t.name(), today);
                if (rule != null) { checkGender(employee, rule); checkService(employee, rule, today); checkAge(employee, rule, today); checkStaffLevel(employee, rule); }
                out.add(view(employee, t, rule, true, null, null, today));
            } catch (PolicyViolation v) {
                out.add(view(employee, t, null, false, v.code(), v.getMessage(), today));
            }
        }
        return out;
    }

    private CategoryView view(Employee e, LeavePolicyRepository.TypeRow t, Rule r, boolean applicable, String code, String message, LocalDate today) {
        String entitlement = null, limits = null, usage = null;
        if (r != null) {
            if (r.entitlementDays() != null) entitlement = r.entitlementDays().stripTrailingZeros().toPlainString() + ("MONTHLY_ACCRUAL_CARRY".equals(r.entitlementMode()) ? " day(s) per completed month" : " days per calendar year");
            List<String> l = new ArrayList<>();
            if (r.maxSpellDays() != null) l.add("max " + r.maxSpellDays() + " days at a time");
            if (r.minSpellDays() != null) l.add("min " + r.minSpellDays() + " days per spell");
            if (r.maxSpellMonths() != null) l.add("max " + r.maxSpellMonths() + " months");
            if (r.annualLimitDays() != null) l.add("max " + r.annualLimitDays().stripTrailingZeros().toPlainString() + " days per year");
            if (r.careerLimitDays() != null) l.add("max " + r.careerLimitDays().stripTrailingZeros().toPlainString() + " days in entire service");
            if (r.maxSpellsPerYear() != null) l.add("max " + r.maxSpellsPerYear() + " spells per year");
            if (r.minAdvanceDays() != null) l.add("apply " + r.minAdvanceDays() + " days in advance");
            limits = l.isEmpty() ? null : String.join("; ", l);
            if (applicable && (r.annualLimitDays() != null || r.careerLimitDays() != null || "NON_DEBIT".equals(r.accountingMode()) && !"NONE".equals(r.entitlementMode()))) {
                BigDecimal yearUsed = repo.sumDays(e.getId(), t.id(), LocalDate.of(today.getYear(), 1, 1), LocalDate.of(today.getYear(), 12, 31), null);
                BigDecimal allUsed = repo.sumDays(e.getId(), t.id(), LocalDate.of(1900, 1, 1), LocalDate.of(2999, 12, 31), null);
                usage = "used " + yearUsed.stripTrailingZeros().toPlainString() + " this year, " + allUsed.stripTrailingZeros().toPlainString() + " in service"
                        + (r.annualLimitDays() != null ? "; remaining this year " + r.annualLimitDays().subtract(yearUsed).max(BigDecimal.ZERO).stripTrailingZeros().toPlainString() : "")
                        + (r.careerLimitDays() != null ? "; remaining in service " + r.careerLimitDays().subtract(allUsed).max(BigDecimal.ZERO).stripTrailingZeros().toPlainString() : "");
            }
        }
        List<String> docs = r == null ? List.of() : repo.evidenceRequirements(r.id()).stream().map(x -> x.evidenceType() + " (" + x.requiredAt().toLowerCase() + ")").toList();
        return new CategoryView(t.id(), t.code(), t.name(), applicable, code, message, r == null ? "BALANCE" : r.accountingMode(), r == null ? null : r.payConsequence(),
                r != null && ("PAY_TREATMENT_UNCONFIRMED".equals(r.payConsequence()) || "HALF_PAY".equals(r.payConsequence())), entitlement, limits, usage, r == null ? null : r.sourceClause(), null,
                r == null || r.authorityConfirmed(), fieldsFor(t.code()), docs);
    }

    /** UI metadata: which category details the application form asks for. The rules themselves are enforced in evaluate(). */
    static List<Field> fieldsFor(String code) {
        List<String> scl = List.of("SPORTS_EVENTS", "CULTURAL_ACTIVITIES", "MOUNTAINEERING_TREKKING", "FAMILY_PLANNING", "RE_EMPLOYED_EX_SERVICEMEN", "NATURAL_CALAMITIES_BANDHS",
                "COOPERATIVE_SOCIETY_MEETINGS", "HINDI_PARISHAD", "ELECTIONS", "DIFFERENTLY_ABLED_CG_EMPLOYEES", "OTHER_PURPOSES");
        return switch (code) {
            case "SCL" -> List.of(new Field("ground", "Ground for Special Casual Leave", "select", true, scl),
                    new Field("procedure", "Family planning: procedure", "select", false, List.of("VASECTOMY", "TUBECTOMY", "LAPAROSCOPY")),
                    new Field("medicalExtension", "Family planning: medical extension (vasectomy up to 12 working days)", "boolean", false, List.of()),
                    new Field("representationLevel", "Sports / cultural: level of representation", "select", false, List.of("NATIONAL", "STATE", "INTER_PSU", "ZONAL")),
                    new Field("pollingDate", "Election: polling day", "date", false, List.of()),
                    new Field("outsideStation", "Election: franchise is exercised outside the station", "boolean", false, List.of()),
                    new Field("shutdownFrom", "Calamity / bandh: shutdown from", "date", false, List.of()),
                    new Field("shutdownTo", "Calamity / bandh: shutdown to", "date", false, List.of()),
                    new Field("purpose", "Differently-abled: purpose", "select", false, List.of("CONFERENCE", "SPECIALISED_TRAINING", "ASSISTIVE_FITTING")));
            case "PATERNITY" -> List.of(new Field("deliveryDate", "Date of delivery (actual or expected)", "date", true, List.of()));
            case "MATERNITY" -> List.of(new Field("deliveryDate", "Date of delivery (actual or expected)", "date", false, List.of()));
            case "MISCARRIAGE" -> List.of(new Field("eventDate", "Date of miscarriage / abortion", "date", false, List.of()));
            case "ADOPTION" -> List.of(new Field("adoptionDate", "Date of valid adoption", "date", true, List.of()), new Field("childDateOfBirth", "Adopted child's date of birth", "date", true, List.of()));
            case "CCL" -> List.of(new Field("childDependentId", "Child (from recorded family details)", "child", true, List.of()), new Field("extremeSituation", "Extreme situation (hospitalisation / serious illness of the child)", "boolean", false, List.of()));
            case "LND" -> List.of(new Field("illness", "Temporary staff: illness", "select", false, List.of("TUBERCULOSIS", "LEPROSY", "CANCER", "MENTAL_ILLNESS", "PROLONGED_TREATMENT")), new Field("medicalGrounds", "Applied on medical grounds", "boolean", true, List.of()), new Field("continuationOfMaternityOrAdoption", "In continuation of maternity leave / adoption of a child under one year", "boolean", false, List.of()));
            case "EOL" -> List.of(new Field("purpose", "Purpose of Extraordinary Leave", "select", true, List.of("NO_OTHER_LEAVE_ADMISSIBLE", "APPLIED_IN_WRITING", "SICKNESS_ON_MEDICAL_CERTIFICATE", "HIGHER_STUDIES", "REGULARISATION_OF_ABSENCE", "PURPOSE_WITHOUT_PAY_AND_ALLOWANCES", "ACADEMIC_FELLOWSHIP")),
                    new Field("appliedInWriting", "I have applied for Extraordinary Leave in writing", "boolean", false, List.of()));
            case "EDUCATIONAL" -> List.of(new Field("course", "Course", "text", true, List.of()), new Field("institution", "Institution", "text", true, List.of()), new Field("connectedWithDuties", "Directly and closely connected with my duties", "boolean", true, List.of()),
                    new Field("studyAbroad", "Study is outside India", "boolean", false, List.of()), new Field("sameFacilityInIndia", "The same facility exists in India", "boolean", false, List.of()), new Field("phd", "Pursuing a PhD", "boolean", false, List.of()));
            case "COMP_CL" -> List.of(new Field("workedDate", "Date worked on weekly off / holiday", "date", true, List.of()));
            case "CONTRACT_LEAVE" -> List.of(new Field("advanceEnjoyment", "Request advance enjoyment (subject to the authority's approval)", "boolean", false, List.of()));
            case "CL" -> List.of(new Field("specialCircumstances", "Special circumstances (only if more than 5 days)", "text", false, List.of()));
            case "EL" -> List.of(new Field("preparatoryToRetirement", "Leave preparatory to retirement (up to 300 days)", "boolean", false, List.of()));
            default -> List.of();
        };
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Entitlement (balance-bearing categories that are provisioned from the rule)
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    /** Credited days a policy-provisioned balance must carry for the application's start date; null when the rule does not provision a balance. */
    public BigDecimal entitlementCredit(Employee e, Rule rule, LocalDate start) {
        if (rule == null || "NONE".equals(rule.entitlementMode()) || rule.entitlementDays() == null) return null;
        if ("ANNUAL_FIXED".equals(rule.entitlementMode())) return rule.entitlementDays();
        var facts = repo.categoryFacts(e.getId());
        LocalDate from = facts.map(LeavePolicyRepository.CategoryFacts::contractStart).orElse(e.getDateOfJoining());
        if (from == null) throw new PolicyViolation("CONTRACT_START_NOT_RECORDED", "The contract start date is needed to accrue monthly leave");
        LocalDate until = facts.map(LeavePolicyRepository.CategoryFacts::contractEnd).filter(ce -> ce != null && ce.isBefore(start)).orElse(start);
        long months = Math.max(0, ChronoUnit.MONTHS.between(from, until.plusDays(1)));
        return rule.entitlementDays().multiply(BigDecimal.valueOf(months));
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Evidence
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    /** Evidence types mandatory at the lifecycle point (SUBMISSION / SANCTION / RESUMPTION), after the rule's waivers and conditions. */
    public List<EvidenceRequirement> requiredEvidence(LeaveApplication a, String phase) {
        if (a.getPolicyRuleId() == null) return List.of();
        return requiredEvidence(a.getPolicyRuleId(), a.getCategoryDetails() == null ? Map.of() : a.getCategoryDetails(), phase);
    }

    public List<EvidenceRequirement> requiredEvidence(Long ruleId, Map<String, Object> d, String phase) {
        List<EvidenceRequirement> out = new ArrayList<>();
        for (EvidenceRequirement req : repo.evidenceRequirements(ruleId)) {
            boolean applies = phase.equals(req.requiredAt())
                    || ("SANCTION".equals(phase) && "SUBMISSION".equals(req.requiredAt()));   // a submission-stage document must also be verified before sanction
            if (!applies) continue;
            if (req.waivedByDetail() != null && flag(d, req.waivedByDetail())) continue;
            if (req.requiredWhenDetail() != null && !derivedFlag(null, d, req.requiredWhenDetail())) continue;
            out.add(req);
        }
        return out;
    }

    private boolean derivedFlag(LeaveApplication a, Map<String, Object> d, String key) {
        if ("purposeMedical".equals(key)) return "SICKNESS_ON_MEDICAL_CERTIFICATE".equals(text(d, "purpose"));
        int eq = key.indexOf('=');
        if (eq > 0) return key.substring(eq + 1).equals(text(d, key.substring(0, eq)));
        return flag(d, key);
    }

    /** Enforced at submission and sanction: every mandatory document is attached (submission) and verified (sanction); a rejected document never satisfies a requirement. */
    public void assertEvidence(LeaveApplication a, String phase) {
        var attached = repo.evidence(a.getId());
        for (EvidenceRequirement req : requiredEvidence(a, phase)) {
            var matches = attached.stream().filter(x -> x.evidenceType().equals(req.evidenceType())).toList();
            boolean sanctionStage = "SANCTION".equals(phase);
            boolean ok = matches.stream().anyMatch(x -> sanctionStage ? "VERIFIED".equals(x.verificationStatus()) : !"REJECTED".equals(x.verificationStatus()));
            if (!ok) {
                boolean rejected = !matches.isEmpty() && matches.stream().allMatch(x -> "REJECTED".equals(x.verificationStatus()));
                String code = matches.isEmpty() || rejected && !sanctionStage ? "EVIDENCE_REQUIRED" : rejected ? "EVIDENCE_REJECTED" : "EVIDENCE_NOT_VERIFIED";
                throw new PolicyViolation(code, req.description() + " [" + req.evidenceType() + "]");
            }
        }
    }

    /** Submission-time fail-closed check: a category whose competent authority the policy does not define cannot be routed. */
    public void assertRoutable(LeaveApplication a) {
        Map<String, Object> snap = a.getPolicySnapshot();
        if (snap != null && Boolean.FALSE.equals(snap.get("authorityConfirmed"))) {
            throw new PolicyViolation("SANCTION_AUTHORITY_NOT_CONFIRMED", "The policy does not define the competent authority for this leave with enough precision; it cannot be routed until the business owner confirms it");
        }
    }

    /** Sanction-time checks that do not depend on evidence: authority definition and the Personnel clearance. */
    public void assertSanctionable(LeaveApplication a) {
        Map<String, Object> snap = a.getPolicySnapshot();
        if (snap == null) return;
        if (Boolean.FALSE.equals(snap.get("authorityConfirmed"))) {
            throw new PolicyViolation("SANCTION_AUTHORITY_NOT_CONFIRMED", "The policy does not define the competent authority for this leave with enough precision; it cannot be routed until the business owner confirms it");
        }
        if (Boolean.TRUE.equals(snap.get("requiresPersonnelClearance")) && a.getPersonnelClearedAt() == null) {
            throw new PolicyViolation("PERSONNEL_CLEARANCE_REQUIRED", "The Personnel Department's clearance / finding must be recorded before this leave is sanctioned");
        }
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    private Map<String, Object> snapshotOf(Rule r, LeaveType type, BigDecimal days, String accounting, String pay, List<String> warnings, Map<String, Object> details, boolean abroad, Map<String, Object> facts) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("leaveType", type.getCode());
        s.put("ruleId", r == null ? null : r.id());
        s.put("ruleVersion", r == null ? null : r.version());
        s.put("sourceClause", r == null ? null : r.sourceClause());
        s.put("employmentCategory", r == null ? null : r.employmentCategory());
        s.put("days", days);
        s.put("accountingMode", accounting);
        s.put("payConsequence", pay);
        s.put("authorityRoleCode", abroad ? "MANAGING_DIRECTOR" : r == null ? null : r.authorityRoleCode());
        s.put("authorityConfirmed", r == null || r.authorityConfirmed());
        s.put("requiresPersonnelClearance", abroad || (r != null && r.requiresPersonnelClearance()));
        s.put("serviceBookEvent", r != null && r.serviceBookEvent());
        s.put("fitnessCertificateRequired", r != null && r.fitnessCertificateRequired());
        s.put("countsForIncrement", r == null || r.countsForIncrement() || incrementCountingPurpose(r, details));
        s.put("payrollIntegrationPending", pay != null && ("PAY_TREATMENT_UNCONFIRMED".equals(pay) || "HALF_PAY".equals(pay)));
        s.put("abroadVisit", abroad);
        s.put("warnings", warnings);
        if (!facts.isEmpty()) s.put("facts", facts);
        return s;
    }

    static boolean flag(Map<String, Object> d, String key) {
        Object v = d.get(key);
        return v instanceof Boolean b ? b : v != null && "true".equalsIgnoreCase(String.valueOf(v));
    }
    static String text(Map<String, Object> d, String key) {
        Object v = d.get(key);
        return v == null || String.valueOf(v).isBlank() ? null : String.valueOf(v).trim();
    }
    static LocalDate date(Map<String, Object> d, String key) {
        String v = text(d, key);
        try { return v == null ? null : LocalDate.parse(v); } catch (RuntimeException ex) { throw new PolicyViolation("INVALID_DATE", key + " must be an ISO date (yyyy-MM-dd)"); }
    }
    static Long num(Map<String, Object> d, String key) {
        Object v = d.get(key);
        if (v == null) return null;
        try { return v instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(v)); } catch (NumberFormatException ex) { return null; }
    }
    private static Map<String, Object> extra(Rule r) {
        try { return r.extraParams() == null ? Map.of() : JSON.readValue(r.extraParams(), new TypeReference<Map<String, Object>>() { }); }
        catch (Exception ex) { throw new IllegalStateException("Malformed extra_params on leave_category_rules " + r.id(), ex); }
    }
    private static boolean extraBool(Rule r, String key) { return Boolean.TRUE.equals(extra(r).get(key)); }
    private static Integer extraInt(Rule r, String key) { return extra(r).get(key) instanceof Number n ? n.intValue() : null; }
    private static Map<String, Object> extraMap(Rule r, String key) { return extra(r).get(key) instanceof Map<?, ?> m ? castMap(m) : Map.of(); }
    @SuppressWarnings("unchecked") private static Map<String, Object> castMap(Map<?, ?> m) { return (Map<String, Object>) m; }
    @SuppressWarnings("unchecked") private static List<String> extraList(Rule r, String key) { return extra(r).get(key) instanceof List<?> l ? (List<String>) l : List.of(); }
}
