package in.gov.jci.hrms.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Gate B classification of every ALMS leave setting: what HR may change through the maker-checker process (GOVERNED_CONFIGURATION / CONFIGURABLE_NOW) and everything that must stay
 * read-only (policy values embedded in accepted accrual code, protected code invariants, master data, derived values, external integrations).
 *
 * <p>Deliberately a closed, code-owned catalogue - never data-driven: HR can neither add an editable parameter nor turn an invariant into one. There is no formula / expression
 * support of any kind; a governed parameter is a bounded number stored in a column of the V118 rule table and evaluated by the accepted policy engine.
 */
public final class LeavePolicyGovernanceCatalog {
    public enum Category { GOVERNED_CONFIGURATION, CODE_INVARIANT, MASTER_DATA, DERIVED, EXTERNAL_INTEGRATION }

    /** The administrative disposition (what the caller may do), finer than the category. */
    public enum Disposition { CONFIGURABLE_NOW, READ_ONLY_POLICY_VALUE, CODE_INVARIANT, MASTER_DATA, DERIVED, EXTERNAL_INTEGRATION }

    public enum Group {
        LEAVE_TYPE("Leave Type"), ELIGIBILITY("Eligibility"), ENTITLEMENT("Entitlement"), ACCRUAL("Accrual"), EVIDENCE("Evidence / Documentation"),
        SPELL_FREQUENCY("Spell / Frequency Limits"), WORKFLOW("Workflow"), INTEGRATION("Integration"), SYSTEM_CONTROL("System Control");
        public final String label;
        Group(String label) { this.label = label; }
    }

    public enum ValueType { INTEGER, DECIMAL_HALF_DAY }

    /** A parameter HR may change: the closed set below. {@code column} is the leave_category_rules column (never taken from user input). */
    public record Parameter(String key, String column, Group group, String label, String description, ValueType type, BigDecimal min, BigDecimal max) { }

    /** One classified setting. {@code editable} is true ONLY for CONFIGURABLE_NOW entries. */
    public record Entry(String key, String name, Category category, Disposition disposition, Group group, boolean editable, boolean versioned, boolean effectiveDated,
                        String source, String rationale, boolean businessConfirmationRequired) { }

    private static BigDecimal n(String v) { return new BigDecimal(v); }

    private static final List<Parameter> PARAMETERS = List.of(
            new Parameter("MIN_SERVICE_MONTHS", "min_service_months", Group.ELIGIBILITY, "Minimum qualifying service (months)", "Completed months of service required before the leave is admissible.", ValueType.INTEGER, n("1"), n("600")),
            new Parameter("MAX_AGE_YEARS", "max_age_years", Group.ELIGIBILITY, "Maximum age (years)", "Age above which the leave is no longer admissible.", ValueType.INTEGER, n("18"), n("70")),
            new Parameter("ENTITLEMENT_DAYS", "entitlement_days", Group.ENTITLEMENT, "Entitlement (days)", "Entitlement quantity of a non-regular employee category (per month or per year as the rule's entitlement mode states).", ValueType.DECIMAL_HALF_DAY, n("0.5"), n("366")),
            new Parameter("ANNUAL_LIMIT_DAYS", "annual_limit_days", Group.SPELL_FREQUENCY, "Annual ceiling (days)", "Maximum days that may be taken in a calendar year.", ValueType.DECIMAL_HALF_DAY, n("0.5"), n("366")),
            new Parameter("CAREER_LIMIT_DAYS", "career_limit_days", Group.SPELL_FREQUENCY, "Career ceiling (days)", "Maximum days that may be taken in the entire service.", ValueType.DECIMAL_HALF_DAY, n("0.5"), n("3650")),
            new Parameter("MIN_SPELL_DAYS", "min_spell_days", Group.SPELL_FREQUENCY, "Minimum spell (days)", "Fewest days a single application may cover.", ValueType.INTEGER, n("1"), n("3650")),
            new Parameter("MAX_SPELL_DAYS", "max_spell_days", Group.SPELL_FREQUENCY, "Maximum spell (days)", "Most days a single application may cover.", ValueType.INTEGER, n("1"), n("3650")),
            new Parameter("MIN_SPELL_MONTHS", "min_spell_months", Group.SPELL_FREQUENCY, "Minimum spell (months)", "Fewest months a single application may cover.", ValueType.INTEGER, n("1"), n("120")),
            new Parameter("MAX_SPELL_MONTHS", "max_spell_months", Group.SPELL_FREQUENCY, "Maximum spell (months)", "Most months a single application may cover.", ValueType.INTEGER, n("1"), n("120")),
            new Parameter("MAX_SPELLS_PER_YEAR", "max_spells_per_year", Group.SPELL_FREQUENCY, "Spells per calendar year", "Frequency limit: applications (spells) allowed in a calendar year.", ValueType.INTEGER, n("1"), n("366")),
            new Parameter("MAX_SPELLS_CAREER", "max_spells_career", Group.SPELL_FREQUENCY, "Spells in entire service", "Frequency limit: applications (spells) allowed in the entire service.", ValueType.INTEGER, n("1"), n("100")),
            new Parameter("MIN_ADVANCE_DAYS", "min_advance_days", Group.WORKFLOW, "Advance notice (days)", "Days before the leave starts by which the application must be submitted.", ValueType.INTEGER, n("1"), n("365")));

    private static final Map<String, Parameter> BY_KEY = index();
    private static final List<Entry> ENTRIES = build();

    private LeavePolicyGovernanceCatalog() { }

    private static Map<String, Parameter> index() {
        Map<String, Parameter> m = new LinkedHashMap<>();
        for (Parameter p : PARAMETERS) m.put(p.key(), p);
        return Map.copyOf(m);
    }

    /** The parameters HR may propose to change, in display order. */
    public static List<Parameter> parameters() { return PARAMETERS; }

    /** The editable parameter with the key, if it is one (invariants, read-only values and unknown keys are empty). */
    public static Optional<Parameter> parameter(String key) { return key == null ? Optional.empty() : Optional.ofNullable(BY_KEY.get(key)); }

    /** Every classified setting (governed parameters first). */
    public static List<Entry> entries() { return ENTRIES; }

    /** The classification of any known key, editable or not. */
    public static Optional<Entry> entry(String key) { return ENTRIES.stream().filter(e -> e.key().equals(key)).findFirst(); }

    private static List<Entry> build() {
        List<Entry> l = new ArrayList<>();
        for (Parameter p : PARAMETERS) {
            l.add(new Entry(p.key(), p.label(), Category.GOVERNED_CONFIGURATION, Disposition.CONFIGURABLE_NOW, p.group(), true, true, true,
                    "leave_category_rules." + p.column(), "Bounded numeric policy parameter of an existing rule (V118 versioned, effective-dated model). Changed only by maker proposal + independent checker approval as a NEW version; "
                    + "an unset limit cannot be introduced and a set limit cannot be removed through this process.", false));
        }
        // ---- read-only policy values (GOVERNED candidates that the approved requirements do not yet make editable) ----------------------------------------------------------------------------
        String bc = "Held in accepted accrual code, not in the versioned rule table; administrative editability is not established by approved requirements (BUSINESS_CONFIRMATION_REQUIRED).";
        l.add(ro("CL_ANNUAL_ENTITLEMENT", "Casual Leave annual entitlement (8)", Group.ENTITLEMENT, "LeaveCreditCalculator.CL_ANNUAL", bc));
        l.add(ro("RH_ANNUAL_ENTITLEMENT", "Restricted Holiday annual entitlement (2)", Group.ENTITLEMENT, "LeaveCreditCalculator.RH_ANNUAL", bc));
        l.add(ro("EL_HALF_YEAR_CREDIT", "Earned Leave half-year credit (15)", Group.ACCRUAL, "LeaveCreditCalculator.EL_HALF / StatutoryLeaveAccrualService", bc));
        l.add(ro("HPL_HALF_YEAR_CREDIT", "Half Pay Leave half-year credit (10)", Group.ACCRUAL, "LeaveCreditCalculator.HPL_HALF / StatutoryLeaveAccrualService", bc));
        l.add(ro("EL_NEW_JOINEE_RATE", "Earned Leave new-joinee rate (2.5 x completed months)", Group.ACCRUAL, "StatutoryLeaveAccrualService.EL_MONTH", bc));
        l.add(ro("HPL_NEW_JOINEE_RATE", "Half Pay Leave new-joinee rate (5/3 x completed months)", Group.ACCRUAL, "StatutoryLeaveAccrualService.creditFor", bc));
        l.add(ro("EL_PERMANENT_CEILING", "Earned Leave permanent ceiling (300) and buffer behaviour", Group.ACCRUAL, "leave_types.max_accumulation_days + LeaveAccrualOrchestrator.reconcileBuffers", bc + " The accepted EL buffer behaviour near 300 must not change."));
        l.add(ro("EL_REDUCTION_BASIS", "Earned Leave reduction ((EOL + dies-non) / 10, max 15)", Group.ACCRUAL, "StatutoryLeaveAccrualService", bc));
        l.add(ro("HPL_REDUCTION_BASIS", "Half Pay Leave reduction (dies-non / 18, max 10)", Group.ACCRUAL, "StatutoryLeaveAccrualService", bc));
        l.add(ro("EL_SPELL_180_300", "Earned Leave spell limits (180 days; 300 preparatory to retirement)", Group.SPELL_FREQUENCY, "LeaveValidationService / LeavePolicyService", bc));
        l.add(ro("EVENT_WINDOWS", "Event-date windows (event field, days / months before and after)", Group.ELIGIBILITY, "leave_category_rules.event_date_field / window_*", "Tied to event-date semantics of the policy engine and to statutory grounds; needs an approved business rule before HR may vary them."));
        l.add(ro("ELIGIBILITY_FLAGS", "Eligibility conditions (gender, children, no-balance-of, suspension / proceedings, probation, spell exception)", Group.ELIGIBILITY, "leave_category_rules.gender_required / max_children_before_event / child_max_age_* / requires_no_balance_of / no_suspension_or_proceedings / max_spell_exception_allowed / advance_waiver_flag",
                "Statutory eligibility conditions; not editable without approved business requirements."));
        l.add(ro("EVIDENCE_REQUIREMENTS", "Supporting-document requirements", Group.EVIDENCE, "leave_category_evidence_requirements", "Carried unchanged into every new rule version; making them editable needs approved business requirements (BUSINESS_CONFIRMATION_REQUIRED)."));
        l.add(ro("HOLIDAY_TREATMENT", "Holiday treatment (count all / exclude non-working)", Group.ACCRUAL, "leave_category_rules.holiday_treatment", bc));
        l.add(ro("WORKFLOW_FLAGS", "Workflow flags (Personnel clearance, fitness certificate, Service Book event, counts for increment)", Group.WORKFLOW, "leave_category_rules.requires_personnel_clearance / fitness_certificate_required / service_book_event / counts_for_increment", bc));
        l.add(ro("CATEGORY_DETAIL_PARAMS", "Structured category rules (extra_params, e.g. Special Casual Leave ground rules)", Group.ELIGIBILITY, "leave_category_rules.extra_params", "Structured JSON evaluated by the engine; never editable as free text and never an expression."));
        // ---- protected code invariants: SYSTEM CONTROL / READ ONLY, no toggle ----------------------------------------------------------------------------------------------------------------------
        for (String[] inv : new String[][] {
                {"APPEND_ONLY_LEDGER", "Append-only Leave ledger", "Ledger entries are never updated or deleted; corrections are compensating entries."},
                {"UNKNOWN_IS_NOT_ZERO", "UNKNOWN is not ZERO", "A missing historical balance stays NULL; it is never treated or displayed as zero."},
                {"IMMUTABLE_PROVENANCE", "Immutable historical provenance", "Source, maker, checker and take-on details of a posting are fixed once written."},
                {"EXACTLY_ONCE_POSTING", "Exactly-once posting", "Each credit / debit is posted once per authoritative posting key."},
                {"IDEMPOTENCY", "Idempotency architecture", "Repeated runs and retries never duplicate a posting."},
                {"UNIQUE_POSTING_CONSTRAINTS", "Unique posting constraints", "Database uniqueness that backs exactly-once posting."},
                {"SOURCE_LINKAGE", "Source linkage", "Every ledger posting links to its source application, run or reconciliation."},
                {"BALANCE_FROM_LEDGER", "Balance derived from the authoritative ledger", "A balance is never edited; it is the sum of ledger entries."},
                {"HISTORICAL_VERSION_PRESERVATION", "Historical rule-version preservation", "A used rule version is immutable; an application stays bound to the version it was created under."},
                {"MAKER_CHECKER_SEPARATION", "Maker-checker separation", "The proposer of a change can never approve it; enforced in service and database."},
                {"TRANSACTION_ATOMICITY", "Transaction atomicity", "A governed transition and its audit commit or roll back together."},
                {"AUDIT_ARCHITECTURE", "Append-only audit", "Audit events are never updated or deleted."},
                {"AUTHORIZATION_ARCHITECTURE", "DB-backed RBAC authorization", "Permissions come from database role assignments, never from token claims or UI state."},
                {"SCOPE_ENFORCEMENT", "Organisational scope / BOLA enforcement", "Central scope evaluation; there is no per-endpoint bypass."},
                {"MIGRATION_IMMUTABILITY", "Migration immutability", "Applied Flyway migrations are never edited; changes are new versions."},
                {"ACCRUAL_ALGORITHM", "Accrual algorithm (proration, DOJ basis, nearest-integer HALF_UP rounding)", "The arithmetic implementing JCI policy; no formula editor, no expression evaluation."},
                {"RULE_RESOLUTION_ALGORITHM", "Rule-resolution algorithm", "One authoritative resolver: rule key + effective date + ACTIVE status + employment category."},
                {"ACCOUNTING_MODE", "Accounting mode (BALANCE / NON_DEBIT / ADVANCE_HPL)", "Determines how a leave posts to the ledger; changing it would change accounting semantics."},
                {"ORDINARY_EOL_NOT_HPL_REDUCTION", "Ordinary EOL does not reduce HPL", "Only dies-non reduces Half Pay Leave; ordinary Extraordinary Leave does not."},
                {"NO_HPL_ACCUMULATION_CEILING", "No HPL accumulation ceiling", "Half Pay Leave has no accepted accumulation ceiling."},
                {"NO_INITIAL_CREDIT_FOR_MIGRATED", "No INITIAL_JOINING_CREDIT for migrated employees", "Historical take-on and new-joinee initialisation are distinct concepts."}}) {
            l.add(new Entry(inv[0], inv[1], Category.CODE_INVARIANT, Disposition.CODE_INVARIANT, Group.SYSTEM_CONTROL, false, false, false, "code / database constraints", inv[2], false));
        }
        // ---- master data --------------------------------------------------------------------------------------------------------------------------------------------------------------------
        l.add(md("LEAVE_TYPE_DEFINITIONS", "Leave type definitions", Group.LEAVE_TYPE, "leave_types", "Managed through the Leave Type master, not versioned policy configuration."));
        l.add(md("EMPLOYMENT_CATEGORIES", "Employment categories / cadre eligibility", Group.ELIGIBILITY, "employee_employment_categories / leave_type_cadre_eligibility", "PIMS reference data."));
        l.add(md("COMBINATION_ALLOWLIST", "Leave combination allow-list", Group.ELIGIBILITY, "leave_combination_allowlist", "Reference list of combinable leave types."));
        l.add(md("HOLIDAY_CALENDAR", "Holiday calendar", Group.ACCRUAL, "holidays", "Managed through the holiday master."));
        l.add(md("SANCTION_AUTHORITY_MATRIX", "Sanction authority routing", Group.WORKFLOW, "leave sanction authority engine (V103)", "Has its own governed engine and page; authority_role_code / authority_confirmed on a rule are not edited here."));
        // ---- derived -------------------------------------------------------------------------------------------------------------------------------------------------------------------------
        l.add(dv("LEAVE_BALANCE", "Current leave balance", "leave ledger"));
        l.add(dv("ACCRUED_AMOUNT", "Accrued amount", "leave ledger / accrual engine"));
        l.add(dv("CALCULATED_ENTITLEMENT", "Calculated (prorated) entitlement", "LeaveCreditCalculator"));
        l.add(dv("REMAINING_ENTITLEMENT", "Remaining entitlement", "leave ledger"));
        l.add(dv("APPLICATION_POLICY_SNAPSHOT", "Application policy snapshot and total days", "leave_applications.policy_snapshot / total_days"));
        // ---- external integrations ----------------------------------------------------------------------------------------------------------------------------------------------------------
        l.add(ex("PAY_CONSEQUENCE", "Pay consequence of a leave (PAID / HALF_PAY / UNPAID ...)", "leave_category_rules.pay_consequence", "Monetary treatment is owned by Payroll; the value is a label the rule carries."));
        l.add(ex("HALF_PAY_PAYROLL", "HALF_PAY Payroll monetary handling", "Payroll", "External engine; not completed by Gate B."));
        l.add(ex("LND_RECOVERY", "Terminal Leave-Not-Due monetary recovery", "Payroll / Terminal Settlement", "External engine; not completed by Gate B."));
        l.add(ex("ATTENDANCE_DEVICE", "Attendance device / facial verification behaviour", "Attendance subsystem", "External device behaviour; real-device UAT is a separate workstream."));
        l.add(ex("SUSPENSION_DIES_NON_MARKER", "Suspension formally treated as dies-non", "data-model gap", "Known data-model gap; its representation is not invented here."));
        l.add(ex("SERVICE_BOOK_POSTING", "Leave to Service Book posting", "Service Book", "Posted by the Leave engine's single Service Book posting path (Gate C); which categories post is the read-only WORKFLOW_FLAGS rule value."));
        return List.copyOf(l);
    }

    private static Entry ro(String key, String name, Group group, String source, String rationale) {
        return new Entry(key, name, Category.GOVERNED_CONFIGURATION, Disposition.READ_ONLY_POLICY_VALUE, group, false, false, false, source, rationale, true);
    }

    private static Entry md(String key, String name, Group group, String source, String rationale) {
        return new Entry(key, name, Category.MASTER_DATA, Disposition.MASTER_DATA, group, false, false, false, source, rationale, false);
    }

    private static Entry dv(String key, String name, String source) {
        return new Entry(key, name, Category.DERIVED, Disposition.DERIVED, Group.SYSTEM_CONTROL, false, false, false, source, "Calculated from authoritative inputs; never directly editable.", false);
    }

    private static Entry ex(String key, String name, String source, String rationale) {
        return new Entry(key, name, Category.EXTERNAL_INTEGRATION, Disposition.EXTERNAL_INTEGRATION, Group.INTEGRATION, false, false, false, source, rationale, false);
    }
}
