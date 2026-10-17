package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.service.LeavePolicyGovernanceCatalog.Parameter;
import in.gov.jci.hrms.service.LeavePolicyGovernanceCatalog.ValueType;
import in.gov.jci.hrms.service.LeavePolicyRepository.Rule;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gate B - controlled administration of the V118 leave-policy rule table. A governed change is a maker PROPOSAL; an independent checker approves it, which appends a NEW rule
 * version (ACTIVE from a FUTURE effective date) and closes the previous head the day before. A rejected or pending proposal never touches {@code leave_category_rules}, so the one
 * resolver ({@link LeavePolicyRepository#effectiveRules}) keeps deciding which version governs a date, and every leave application stays bound to the version it was created under
 * (leave_applications.policy_rule_id / policy_snapshot) - nothing historical is ever recalculated or edited.
 *
 * <p>Only the closed set of {@link LeavePolicyGovernanceCatalog#parameters()} can be proposed: never an invariant, never a formula, never a free-form value. Authorization (permission +
 * ALL_JCI scope) is enforced at the API; maker != checker is enforced here and again by the database.
 */
@Service
public class LeavePolicyGovernanceService {
    static final Set<String> CATEGORIES = Set.of("REGULAR", "CASUAL", "CONTRACTUAL", "OUTSOURCED");
    private static final Pattern KEY = Pattern.compile("^([A-Z0-9_]{1,40}):([A-Z]{1,20})$");
    private static final ObjectMapper JSON = new ObjectMapper();

    public record Issue(String code, String message) { }

    /** A governance refusal. The message carries every stable code ("CODE: text; CODE: text"). */
    public static class GovernanceViolation extends BusinessRuleViolationException {
        private final List<Issue> issues;
        public GovernanceViolation(String code, String message) { this(List.of(new Issue(code, message))); }
        public GovernanceViolation(List<Issue> issues) { super(join(issues)); this.issues = List.copyOf(issues); }
        public List<Issue> issues() { return issues; }
        private static String join(List<Issue> issues) { return String.join("; ", issues.stream().map(i -> i.code() + ": " + i.message()).toList()); }
    }

    public record ParameterValue(String key, String label, String group, String description, BigDecimal value, boolean editable) { }
    public record RuleVersionView(String ruleKey, String leaveTypeCode, String leaveTypeName, String employmentCategory, int version, LocalDate effectiveFrom, LocalDate effectiveTo,
                                  String status, String lifecycle, List<ParameterValue> parameters, String sourceClause, String origin, String proposalRef, String proposedBy,
                                  String approvedBy, Instant approvedAt) { }
    public record RuleView(String ruleKey, String leaveTypeCode, String leaveTypeName, String employmentCategory, String scope, RuleVersionView current, List<RuleVersionView> future,
                           boolean openProposal) { }
    public record Change(String key, String label, BigDecimal currentValue, BigDecimal proposedValue) { }
    public record PreviewResult(String ruleKey, String category, String scope, boolean valid, List<Issue> issues, List<Change> changes, Integer currentVersion, LocalDate currentEffectiveFrom,
                                LocalDate currentEffectiveTo, Integer proposedVersion, LocalDate proposedEffectiveFrom, boolean prospective, boolean historicalRecalculation, String note) { }
    public record ProposalRequest(String ruleKey, Map<String, BigDecimal> changes, LocalDate effectiveFrom, String reason, String reference) { }
    public record ProposalView(String proposalRef, String ruleKey, String leaveTypeCode, String employmentCategory, String status, int baseVersion, int proposedVersion, List<Change> changes,
                               LocalDate effectiveFrom, String reason, String reference, String proposedBy, Instant proposedAt, String decidedBy, Instant decidedAt, String decisionRemarks,
                               Integer resultingVersion) { }
    public record AuditView(String proposalRef, String ruleKey, String category, String action, String statusAfter, int previousVersion, int newVersion, Map<String, BigDecimal> previousSnapshot,
                            Map<String, BigDecimal> newSnapshot, List<String> changedFields, LocalDate effectiveFrom, String proposedBy, Instant proposedAt, String decidedBy, Instant actionAt,
                            String reason, String reference, String scope, String correlationId) { }

    private record Key(long typeId, String typeCode, String typeName, String category) {
        String text() { return typeCode + ":" + (category == null ? "ANY" : category); }
        String scope() { return "JCI-wide / " + (category == null ? "all employment categories" : category + " employees"); }
    }

    private record Row(long id, Key key, int version, LocalDate from, LocalDate to, String status, String sourceClause, Map<String, BigDecimal> values, String proposalRef,
                       String makerCode, String checkerCode, Instant approvedAt) { }

    private final JdbcTemplate jdbc;
    private final LeavePolicyRepository policyRepo;
    private Clock clock = Clock.system(LeavePolicyService.IST);

    public LeavePolicyGovernanceService(JdbcTemplate jdbc, LeavePolicyRepository policyRepo) { this.jdbc = jdbc; this.policyRepo = policyRepo; }

    /** Test seam: the business date is the only clock the governance rules read. */
    void setClock(Clock clock) { this.clock = clock; }

    private LocalDate today() { return LocalDate.now(clock); }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Reads: current / future / history / version
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<RuleView> rules() {
        List<RuleView> out = new ArrayList<>();
        var keys = jdbc.query("SELECT DISTINCT t.id, t.code, t.name, r.employment_category FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id WHERE t.deleted_at IS NULL "
                        + "AND EXISTS (SELECT 1 FROM leave_category_rules a WHERE a.leave_type_id = r.leave_type_id AND a.employment_category IS NOT DISTINCT FROM r.employment_category AND a.status = 'ACTIVE') "
                        + "ORDER BY t.code, r.employment_category NULLS FIRST",
                (rs, n) -> new Key(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)));
        for (Key k : keys) out.add(ruleView(k));
        return out;
    }

    @Transactional(readOnly = true)
    public RuleView rule(String ruleKey) { return ruleView(existingKey(ruleKey)); }

    @Transactional(readOnly = true)
    public List<RuleVersionView> versions(String ruleKey) {
        Key k = existingKey(ruleKey);
        LocalDate today = today();
        return rows(k).stream().map(r -> toView(r, today)).toList();
    }

    @Transactional(readOnly = true)
    public RuleVersionView version(String ruleKey, int version) {
        Key k = existingKey(ruleKey);
        LocalDate today = today();
        return rows(k).stream().filter(r -> r.version() == version).findFirst().map(r -> toView(r, today))
                .orElseThrow(() -> new GovernanceViolation("RULE_VERSION_NOT_FOUND", "Version " + version + " of " + k.text() + " does not exist"));
    }

    @Transactional(readOnly = true)
    public List<RuleVersionView> future(String ruleKey) {
        Key k = existingKey(ruleKey);
        LocalDate today = today();
        return rows(k).stream().filter(r -> "ACTIVE".equals(r.status()) && r.from().isAfter(today)).map(r -> toView(r, today)).toList();
    }

    private RuleView ruleView(Key k) {
        LocalDate today = today();
        List<Row> all = rows(k);
        // "current" is what the ONE resolver returns for today - never re-derived here
        Optional<Rule> resolved = policyRepo.resolveForCategory(k.typeId(), k.category(), today);
        RuleVersionView current = resolved.flatMap(rule -> all.stream().filter(r -> r.id() == rule.id()).findFirst()).map(r -> toView(r, today)).orElse(null);
        List<RuleVersionView> future = all.stream().filter(r -> "ACTIVE".equals(r.status()) && r.from().isAfter(today)).map(r -> toView(r, today)).toList();
        boolean open = jdbc.queryForObject("SELECT count(*) FROM leave_policy_change_proposals WHERE leave_type_id = ? AND employment_category IS NOT DISTINCT FROM ? AND status = 'PROPOSED'",
                Integer.class, k.typeId(), k.category()) > 0;
        return new RuleView(k.text(), k.typeCode(), k.typeName(), k.category(), k.scope(), current, future, open);
    }

    private RuleVersionView toView(Row r, LocalDate today) {
        String lifecycle = "RETIRED".equals(r.status()) ? "RETIRED" : r.from().isAfter(today) ? "FUTURE_EFFECTIVE" : (r.to() != null && r.to().isBefore(today)) ? "RETIRED" : "ACTIVE";
        List<ParameterValue> params = new ArrayList<>();
        for (Parameter p : LeavePolicyGovernanceCatalog.parameters()) {
            BigDecimal v = r.values().get(p.key());
            if (v != null) params.add(new ParameterValue(p.key(), p.label(), p.group().label, p.description(), v, true));
        }
        return new RuleVersionView(r.key().text(), r.key().typeCode(), r.key().typeName(), r.key().category(), r.version(), r.from(), r.to(), r.status(), lifecycle, params, r.sourceClause(),
                r.proposalRef() == null ? "MIGRATION_SEED" : "GOVERNED_CHANGE", r.proposalRef(), r.makerCode(), r.checkerCode(), r.approvedAt());
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Preview (validation only - persists nothing) and proposal
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PreviewResult preview(ProposalRequest req) {
        Key k = existingKey(req == null ? null : req.ruleKey());
        LocalDate today = today();
        List<Row> all = rows(k);
        Row head = all.get(all.size() - 1);
        List<Issue> issues = validate(k, head, all, req, today, Mode.PREVIEW);
        List<Change> changes = changesOf(head.values(), req.changes());
        Row current = policyRepo.resolveForCategory(k.typeId(), k.category(), today).flatMap(rule -> all.stream().filter(r -> r.id() == rule.id()).findFirst()).orElse(null);
        return new PreviewResult(k.text(), "GOVERNED_CONFIGURATION", k.scope(), issues.isEmpty(), issues, changes, current == null ? null : current.version(), current == null ? null : current.from(),
                current == null ? null : current.to(), head.version() + 1, req.effectiveFrom(), true, false,
                "Prospective only: the new version governs applications starting on or after its effective date; every existing application keeps the version it was created under and no historical leave is recalculated.");
    }

    @Transactional
    public ProposalView propose(ProposalRequest req, Long makerEmployeeId) {
        if (makerEmployeeId == null) throw new AccessDeniedException("An authenticated employee is required");
        Key k = existingKey(req == null ? null : req.ruleKey());
        lockType(k);
        LocalDate today = today();
        List<Row> all = rows(k);
        Row head = all.get(all.size() - 1);
        List<Issue> issues = validate(k, head, all, req, today, Mode.PROPOSE);
        if (!issues.isEmpty()) throw new GovernanceViolation(issues);
        Map<String, BigDecimal> normalised = normalise(req.changes());
        String ref = String.format("LPC-%d-%06d", today.getYear(), jdbc.queryForObject("SELECT nextval('leave_policy_change_ref_seq')", Long.class));
        Long id;
        try {
            id = jdbc.queryForObject("INSERT INTO leave_policy_change_proposals (proposal_ref, rule_key, leave_type_id, employment_category, base_rule_id, base_version, proposed_version, proposed_changes, "
                            + "previous_values, effective_from, reason, reference, maker_employee_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?) RETURNING id", Long.class,
                    ref, k.text(), k.typeId(), k.category(), head.id(), head.version(), head.version() + 1, toJson(normalised), toJson(head.values()), java.sql.Date.valueOf(req.effectiveFrom()),
                    req.reason().trim(), req.reference().trim(), makerEmployeeId);
        } catch (DuplicateKeyException ex) {
            throw new GovernanceViolation("OPEN_PROPOSAL_EXISTS", "A change proposal for " + k.text() + " is already awaiting a decision, or this version was already proposed");
        }
        audit(id, ref, k, "PROPOSED", "PROPOSED", head.version(), head.version() + 1, head.values(), merged(head.values(), normalised), normalised.keySet(), req.effectiveFrom(), makerEmployeeId, null,
                req.reason().trim(), req.reference().trim());
        return proposal(ref);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Decision (checker)
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public ProposalView approve(String proposalRef, Long checkerEmployeeId, String remarks) {
        Map<String, Object> p = lockedPending(proposalRef, checkerEmployeeId);
        Key k = existingKey((String) p.get("rule_key"));
        lockType(k);
        LocalDate today = today();
        List<Row> all = rows(k);
        Row head = all.get(all.size() - 1);
        if (head.id() != (Long) p.get("base_rule_id")) {
            throw new GovernanceViolation("BASE_VERSION_STALE", "Version " + head.version() + " of " + k.text() + " was created after this proposal was made; propose the change again");
        }
        Map<String, BigDecimal> changes = fromJson((String) p.get("changes_json"));
        LocalDate effectiveFrom = ((java.sql.Date) p.get("effective_from")).toLocalDate();
        List<Issue> issues = validate(k, head, all, new ProposalRequest(k.text(), changes, effectiveFrom, null, null), today, Mode.APPROVE);
        if (!issues.isEmpty()) throw new GovernanceViolation(issues);

        int newVersion = head.version() + 1;
        long ruleId = insertVersion(head, newVersion, effectiveFrom, changes, proposalRef, (String) p.get("reason"));
        jdbc.update("INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail) "
                + "SELECT ?, evidence_type, description, required_at, waived_by_detail, required_when_detail FROM leave_category_evidence_requirements WHERE rule_id = ?", ruleId, head.id());
        jdbc.update("UPDATE leave_category_rules SET effective_to = ? WHERE id = ? AND effective_to IS NULL", java.sql.Date.valueOf(effectiveFrom.minusDays(1)), head.id());
        jdbc.update("UPDATE leave_policy_change_proposals SET status = 'APPROVED', checker_employee_id = ?, decided_at = now(), decision_remarks = ?, resulting_rule_id = ? WHERE id = ?",
                checkerEmployeeId, blankToNull(remarks), ruleId, p.get("id"));
        audit((Long) p.get("id"), proposalRef, k, "APPROVED", "APPROVED", head.version(), newVersion, head.values(), merged(head.values(), changes), changes.keySet(), effectiveFrom,
                (Long) p.get("maker_employee_id"), checkerEmployeeId, (String) p.get("reason"), (String) p.get("reference"));
        return proposal(proposalRef);
    }

    @Transactional
    public ProposalView reject(String proposalRef, Long checkerEmployeeId, String remarks) {
        Map<String, Object> p = lockedPending(proposalRef, checkerEmployeeId);
        if (remarks == null || remarks.isBlank()) throw new GovernanceViolation("REMARKS_REQUIRED", "The reason for rejecting a proposal must be recorded");
        Key k = existingKey((String) p.get("rule_key"));
        Map<String, BigDecimal> changes = fromJson((String) p.get("changes_json"));
        Map<String, BigDecimal> previous = fromJson((String) p.get("previous_json"));
        jdbc.update("UPDATE leave_policy_change_proposals SET status = 'REJECTED', checker_employee_id = ?, decided_at = now(), decision_remarks = ? WHERE id = ?", checkerEmployeeId, remarks.trim(), p.get("id"));
        audit((Long) p.get("id"), proposalRef, k, "REJECTED", "REJECTED", (Integer) p.get("base_version"), (Integer) p.get("proposed_version"), previous, merged(previous, changes), changes.keySet(),
                ((java.sql.Date) p.get("effective_from")).toLocalDate(), (Long) p.get("maker_employee_id"), checkerEmployeeId, remarks.trim(), (String) p.get("reference"));
        return proposal(proposalRef);
    }

    /** The pending proposal, row-locked; the decider must not be its maker. */
    private Map<String, Object> lockedPending(String ref, Long checkerEmployeeId) {
        if (checkerEmployeeId == null) throw new AccessDeniedException("An authenticated employee is required");
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT p.*, p.proposed_changes::text AS changes_json, p.previous_values::text AS previous_json FROM leave_policy_change_proposals p WHERE p.proposal_ref = ? FOR UPDATE",
                ref == null ? "" : ref.trim());
        if (rows.isEmpty()) throw new GovernanceViolation("PROPOSAL_NOT_FOUND", "No such policy change proposal");
        Map<String, Object> p = rows.get(0);
        if (!"PROPOSED".equals(p.get("status"))) throw new GovernanceViolation("INVALID_STATUS_TRANSITION", "The proposal is " + p.get("status") + "; only a PROPOSED change can be decided");
        if (checkerEmployeeId.equals(p.get("maker_employee_id"))) throw new AccessDeniedException("SELF_APPROVAL_FORBIDDEN: the maker of a policy change cannot approve or reject it");
        return p;
    }

    private long insertVersion(Row head, int newVersion, LocalDate effectiveFrom, Map<String, BigDecimal> changes, String ref, String reason) {
        String note = "Governed change " + ref + ": " + reason;
        StringBuilder cols = new StringBuilder(), sel = new StringBuilder();
        List<Object> args = new ArrayList<>(List.of(newVersion, java.sql.Date.valueOf(effectiveFrom), note.substring(0, Math.min(note.length(), 1000))));   // placeholders in SELECT-list order
        for (Parameter p : LeavePolicyGovernanceCatalog.parameters()) {          // columns come from the closed catalogue, never from input
            cols.append(", ").append(p.column());
            if (changes.containsKey(p.key())) { sel.append(", ?::").append(p.type() == ValueType.INTEGER ? "integer" : "numeric"); args.add(changes.get(p.key())); }
            else sel.append(", r.").append(p.column());
        }
        args.add(head.id());
        return jdbc.queryForObject("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, max_children_before_event, "
                + "child_max_age_years, child_max_age_months_at_event, max_spell_exception_allowed, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, "
                + "requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, advance_enjoyment_allowed, authority_role_code, authority_confirmed, "
                + "requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note" + cols + ") "
                + "SELECT r.leave_type_id, r.employment_category, r.strict_category, ?, ?, NULL, 'ACTIVE', r.gender_required, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, "
                + "r.max_spell_exception_allowed, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, r.window_after_event_days, r.window_after_event_months, r.requires_no_balance_of, "
                + "r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, r.pay_consequence, r.entitlement_mode, r.advance_enjoyment_allowed, r.authority_role_code, r.authority_confirmed, "
                + "r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, r.extra_params, r.source_clause, ?" + sel + " "
                + "FROM leave_category_rules r WHERE r.id = ? RETURNING id", Long.class, args.toArray());
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Validation (server side; the frontend is never trusted)
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    /** PREVIEW: validation only (conflicts included, free text optional). PROPOSE: everything. APPROVE: re-check of the stored proposal against the live rule (the proposal itself is the open one). */
    private enum Mode { PREVIEW, PROPOSE, APPROVE }

    private List<Issue> validate(Key k, Row head, List<Row> all, ProposalRequest req, LocalDate today, Mode mode) {
        List<Issue> issues = new ArrayList<>();
        if (req == null) { issues.add(new Issue("REQUEST_REQUIRED", "A change request is required")); return issues; }
        if (!"ACTIVE".equals(head.status())) issues.add(new Issue("RULE_NOT_ACTIVE", "The latest version of " + k.text() + " is " + head.status() + "; a retired rule cannot be changed"));
        if (head.to() != null) issues.add(new Issue("RULE_PERIOD_CLOSED", "The latest version of " + k.text() + " has a closed effective period"));
        // another ACTIVE version whose period is open-ended or reaches the head's start overlaps it (a closed predecessor ends the day before the head starts)
        long otherOpen = all.stream().filter(r -> r.id() != head.id() && "ACTIVE".equals(r.status()) && (r.to() == null || !r.to().isBefore(head.from()))).count();
        if (otherOpen > 0) issues.add(new Issue("OVERLAPPING_ACTIVE_VERSION", "More than one ACTIVE version of " + k.text() + " overlaps the current period; resolve the overlap before proposing a change"));
        if (req.changes() == null || req.changes().isEmpty()) issues.add(new Issue("NO_CHANGES", "At least one parameter change is required"));
        else {
            for (Map.Entry<String, BigDecimal> c : req.changes().entrySet()) checkParameter(head, c.getKey(), c.getValue(), issues);
            Map<String, BigDecimal> merged = merged(head.values(), req.changes());
            relation(merged, "MIN_SPELL_DAYS", "MAX_SPELL_DAYS", "minimum spell (days)", "maximum spell (days)", issues);
            relation(merged, "MIN_SPELL_MONTHS", "MAX_SPELL_MONTHS", "minimum spell (months)", "maximum spell (months)", issues);
            relation(merged, "ANNUAL_LIMIT_DAYS", "CAREER_LIMIT_DAYS", "annual ceiling", "career ceiling", issues);
        }
        if (req.effectiveFrom() == null) issues.add(new Issue("EFFECTIVE_DATE_REQUIRED", "An effective date is required"));
        else {
            if (!req.effectiveFrom().isAfter(today)) issues.add(new Issue("EFFECTIVE_DATE_NOT_FUTURE", "A policy change is prospective: its effective date must be after today (" + today + "); history is never rewritten"));
            if (!req.effectiveFrom().isAfter(head.from())) issues.add(new Issue("EFFECTIVE_DATE_BEFORE_CURRENT_VERSION", "The effective date must be after the current version's effective date (" + head.from() + ")"));
        }
        if (mode == Mode.PROPOSE) {
            if (req.reason() == null || req.reason().isBlank()) issues.add(new Issue("REASON_REQUIRED", "The reason for the change is required"));
            else if (req.reason().length() > 1000) issues.add(new Issue("REASON_TOO_LONG", "The reason must not exceed 1000 characters"));
            if (req.reference() == null || req.reference().isBlank()) issues.add(new Issue("REFERENCE_REQUIRED", "The authorising document / circular reference is required"));
            else if (req.reference().length() > 255) issues.add(new Issue("REFERENCE_TOO_LONG", "The reference must not exceed 255 characters"));
        }
        if (mode != Mode.APPROVE
                && jdbc.queryForObject("SELECT count(*) FROM leave_policy_change_proposals WHERE leave_type_id = ? AND employment_category IS NOT DISTINCT FROM ? AND status = 'PROPOSED'", Integer.class, k.typeId(), k.category()) > 0) {
            issues.add(new Issue("OPEN_PROPOSAL_EXISTS", "A change proposal for " + k.text() + " is already awaiting a decision"));
        }
        return issues;
    }

    private void checkParameter(Row head, String key, BigDecimal value, List<Issue> issues) {
        Optional<Parameter> param = LeavePolicyGovernanceCatalog.parameter(key);
        if (param.isEmpty()) {
            var entry = LeavePolicyGovernanceCatalog.entry(key);
            if (entry.isEmpty()) issues.add(new Issue("UNSUPPORTED_PARAMETER", "'" + key + "' is not a known Leave policy setting"));
            else if (entry.get().disposition() == LeavePolicyGovernanceCatalog.Disposition.CODE_INVARIANT) issues.add(new Issue("CODE_INVARIANT_NOT_EDITABLE", entry.get().name() + " is a protected system control and cannot be changed through configuration"));
            else issues.add(new Issue("PARAMETER_NOT_EDITABLE", entry.get().name() + " is " + entry.get().disposition() + " and is not editable through Rules & Configuration"));
            return;
        }
        Parameter p = param.get();
        if (value == null) { issues.add(new Issue("VALUE_REQUIRED", p.label() + ": a value is required")); return; }
        BigDecimal current = head.values().get(key);
        if (current == null) { issues.add(new Issue("PARAMETER_NOT_SET_ON_RULE", p.label() + " is not set on " + head.key().text() + "; a limit cannot be introduced through this process")); return; }
        if (value.signum() <= 0) { issues.add(new Issue("VALUE_NOT_POSITIVE", p.label() + " must be greater than zero")); return; }
        if (value.compareTo(p.min()) < 0 || value.compareTo(p.max()) > 0) { issues.add(new Issue("VALUE_OUT_OF_RANGE", p.label() + " must be between " + p.min().toPlainString() + " and " + p.max().toPlainString())); return; }
        if (p.type() == ValueType.INTEGER && value.stripTrailingZeros().scale() > 0) { issues.add(new Issue("NOT_A_WHOLE_NUMBER", p.label() + " must be a whole number")); return; }
        if (p.type() == ValueType.DECIMAL_HALF_DAY && value.multiply(BigDecimal.valueOf(2)).stripTrailingZeros().scale() > 0) { issues.add(new Issue("NOT_A_HALF_DAY_MULTIPLE", p.label() + " must be a multiple of half a day")); return; }
        if (value.compareTo(current) == 0) issues.add(new Issue("VALUE_UNCHANGED", p.label() + " already has this value"));
    }

    private static void relation(Map<String, BigDecimal> merged, String lowKey, String highKey, String lowLabel, String highLabel, List<Issue> issues) {
        BigDecimal low = merged.get(lowKey), high = merged.get(highKey);
        if (low != null && high != null && low.compareTo(high) > 0) issues.add(new Issue("INVALID_LIMIT_RELATION", "The " + lowLabel + " cannot exceed the " + highLabel));
    }

    private List<Change> changesOf(Map<String, BigDecimal> currentValues, Map<String, BigDecimal> proposed) {
        List<Change> out = new ArrayList<>();
        if (proposed == null) return out;
        for (Map.Entry<String, BigDecimal> c : proposed.entrySet()) {
            String label = LeavePolicyGovernanceCatalog.entry(c.getKey()).map(LeavePolicyGovernanceCatalog.Entry::name).orElse(c.getKey());
            out.add(new Change(c.getKey(), label, currentValues.get(c.getKey()), c.getValue()));
        }
        return out;
    }

    private static Map<String, BigDecimal> merged(Map<String, BigDecimal> base, Map<String, BigDecimal> changes) {
        Map<String, BigDecimal> m = new LinkedHashMap<>(base);
        if (changes != null) m.putAll(changes);
        return m;
    }

    /** Canonical scale: whole numbers for INTEGER parameters, one decimal for the half-day parameters. */
    private static Map<String, BigDecimal> normalise(Map<String, BigDecimal> changes) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        for (Parameter p : LeavePolicyGovernanceCatalog.parameters()) {
            BigDecimal v = changes.get(p.key());
            if (v != null) out.put(p.key(), v.setScale(p.type() == ValueType.INTEGER ? 0 : 1, java.math.RoundingMode.UNNECESSARY));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // Proposals and audit (reads)
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    private static final String PROPOSAL_SQL = "SELECT p.*, p.proposed_changes::text AS changes_json, p.previous_values::text AS previous_json, t.code AS type_code, mk.employee_code AS maker_code, ck.employee_code AS checker_code, rr.version AS resulting_version "
            + "FROM leave_policy_change_proposals p JOIN leave_types t ON t.id = p.leave_type_id JOIN employees mk ON mk.id = p.maker_employee_id "
            + "LEFT JOIN employees ck ON ck.id = p.checker_employee_id LEFT JOIN leave_category_rules rr ON rr.id = p.resulting_rule_id ";

    @Transactional(readOnly = true)
    public List<ProposalView> proposals(String status, String ruleKey) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (status != null && !status.isBlank()) {
            if (!Set.of("PROPOSED", "APPROVED", "REJECTED").contains(status)) throw new GovernanceViolation("UNSUPPORTED_STATUS", "Status must be PROPOSED, APPROVED or REJECTED");
            where.append(" AND p.status = ?"); args.add(status);
        }
        if (ruleKey != null && !ruleKey.isBlank()) { where.append(" AND p.rule_key = ?"); args.add(existingKey(ruleKey).text()); }
        return jdbc.query(PROPOSAL_SQL + where + " ORDER BY p.id DESC", (rs, n) -> proposalOf(rs), args.toArray());
    }

    @Transactional(readOnly = true)
    public ProposalView proposal(String ref) {
        return jdbc.query(PROPOSAL_SQL + " WHERE p.proposal_ref = ?", (rs, n) -> proposalOf(rs), ref == null ? "" : ref.trim()).stream().findFirst()
                .orElseThrow(() -> new GovernanceViolation("PROPOSAL_NOT_FOUND", "No such policy change proposal"));
    }

    private ProposalView proposalOf(ResultSet rs) throws SQLException {
        Map<String, BigDecimal> changes = fromJson(rs.getString("changes_json")), previous = fromJson(rs.getString("previous_json"));
        Integer resulting = rs.getObject("resulting_version", Integer.class);
        return new ProposalView(rs.getString("proposal_ref"), rs.getString("rule_key"), rs.getString("type_code"), rs.getString("employment_category"), rs.getString("status"), rs.getInt("base_version"),
                rs.getInt("proposed_version"), changesOf(previous, changes), rs.getDate("effective_from").toLocalDate(), rs.getString("reason"), rs.getString("reference"), rs.getString("maker_code"),
                rs.getTimestamp("proposed_at").toInstant(), rs.getString("checker_code"), rs.getTimestamp("decided_at") == null ? null : rs.getTimestamp("decided_at").toInstant(),
                rs.getString("decision_remarks"), resulting);
    }

    @Transactional(readOnly = true)
    public List<AuditView> audit(String ruleKey, String proposalRef) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (ruleKey != null && !ruleKey.isBlank()) { where.append(" AND a.rule_key = ?"); args.add(existingKey(ruleKey).text()); }
        if (proposalRef != null && !proposalRef.isBlank()) { where.append(" AND a.proposal_ref = ?"); args.add(proposalRef.trim()); }
        return jdbc.query("SELECT a.*, mk.employee_code AS maker_code, ck.employee_code AS checker_code FROM leave_policy_change_audit a JOIN employees mk ON mk.id = a.maker_employee_id "
                + "LEFT JOIN employees ck ON ck.id = a.checker_employee_id" + where + " ORDER BY a.id", (rs, n) -> new AuditView(rs.getString("proposal_ref"), rs.getString("rule_key"), rs.getString("category"),
                rs.getString("action"), rs.getString("status_after"), rs.getInt("previous_version"), rs.getInt("new_version"), fromJson(rs.getString("previous_snapshot")), fromJson(rs.getString("new_snapshot")),
                fromJsonList(rs.getString("changed_fields")), rs.getDate("effective_from").toLocalDate(), rs.getString("maker_code"), rs.getTimestamp("proposed_at").toInstant(), rs.getString("checker_code"),
                rs.getTimestamp("action_at").toInstant(), rs.getString("reason"), rs.getString("reference"), rs.getString("scope"), rs.getString("correlation_id")), args.toArray());
    }

    private void audit(Long proposalId, String ref, Key k, String action, String statusAfter, int previousVersion, int newVersion, Map<String, BigDecimal> previous, Map<String, BigDecimal> next,
                       Set<String> changed, LocalDate effectiveFrom, Long makerId, Long checkerId, String reason, String reference) {
        Instant proposedAt = jdbc.queryForObject("SELECT proposed_at FROM leave_policy_change_proposals WHERE id = ?", java.sql.Timestamp.class, proposalId).toInstant();
        jdbc.update("INSERT INTO leave_policy_change_audit (proposal_id, proposal_ref, rule_key, action, status_after, previous_version, new_version, previous_snapshot, new_snapshot, changed_fields, "
                        + "effective_from, maker_employee_id, proposed_at, checker_employee_id, reason, reference, scope, correlation_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?)",
                proposalId, ref, k.text(), action, statusAfter, previousVersion, newVersion, toJson(previous), toJson(next), toJson(new ArrayList<>(changed)), java.sql.Date.valueOf(effectiveFrom), makerId,
                java.sql.Timestamp.from(proposedAt), "PROPOSED".equals(action) ? null : checkerId, reason, reference, k.scope(), ref);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------------
    // plumbing
    // ------------------------------------------------------------------------------------------------------------------------------------------------

    private Key existingKey(String raw) {
        Matcher m = KEY.matcher(raw == null ? "" : raw.trim());
        if (!m.matches()) throw new GovernanceViolation("MALFORMED_RULE_KEY", "A rule key has the form LEAVE_TYPE_CODE:CATEGORY (e.g. PATERNITY:REGULAR), or LEAVE_TYPE_CODE:ANY for a category-less rule");
        String category = "ANY".equals(m.group(2)) ? null : m.group(2);
        if (category != null && !CATEGORIES.contains(category)) throw new GovernanceViolation("UNSUPPORTED_CATEGORY", "'" + category + "' is not an employment category (REGULAR, CASUAL, CONTRACTUAL, OUTSOURCED)");
        var type = jdbc.query("SELECT id, code, name FROM leave_types WHERE code = ? AND deleted_at IS NULL", (rs, n) -> new Key(rs.getLong(1), rs.getString(2), rs.getString(3), category), m.group(1));
        if (type.isEmpty()) throw new GovernanceViolation("UNSUPPORTED_RULE", "'" + m.group(1) + "' is not a leave type that has policy rules");
        Key k = type.get(0);
        if (rows(k).isEmpty()) throw new GovernanceViolation("RULE_NOT_FOUND", "There is no policy rule " + k.text());
        return k;
    }

    /** Serialises concurrent governance of one leave type (FOR NO KEY UPDATE does not block the foreign-key checks of applications). */
    private void lockType(Key k) { jdbc.queryForObject("SELECT id FROM leave_types WHERE id = ? FOR NO KEY UPDATE", Long.class, k.typeId()); }

    private static final String ROW_SQL = "SELECT r.*, p.proposal_ref, p.decided_at, mk.employee_code AS maker_code, ck.employee_code AS checker_code FROM leave_category_rules r "
            + "LEFT JOIN leave_policy_change_proposals p ON p.resulting_rule_id = r.id LEFT JOIN employees mk ON mk.id = p.maker_employee_id LEFT JOIN employees ck ON ck.id = p.checker_employee_id "
            + "WHERE r.leave_type_id = ? AND r.employment_category IS NOT DISTINCT FROM ? ORDER BY r.version, r.id";

    private List<Row> rows(Key k) {
        return jdbc.query(ROW_SQL, (RowMapper<Row>) (rs, n) -> {
            Map<String, BigDecimal> values = new LinkedHashMap<>();
            for (Parameter p : LeavePolicyGovernanceCatalog.parameters()) values.put(p.key(), rs.getBigDecimal(p.column()));
            return new Row(rs.getLong("id"), k, rs.getInt("version"), rs.getDate("effective_from").toLocalDate(), rs.getDate("effective_to") == null ? null : rs.getDate("effective_to").toLocalDate(),
                    rs.getString("status"), rs.getString("source_clause"), values, rs.getString("proposal_ref"), rs.getString("maker_code"), rs.getString("checker_code"),
                    rs.getTimestamp("decided_at") == null ? null : rs.getTimestamp("decided_at").toInstant());
        }, k.typeId(), k.category());
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static String toJson(Object o) {
        try { return JSON.writeValueAsString(o); } catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    private static Map<String, BigDecimal> fromJson(String s) {
        try { return JSON.readValue(s, new TypeReference<LinkedHashMap<String, BigDecimal>>() { }); } catch (JsonProcessingException ex) { throw new IllegalStateException("Malformed policy snapshot", ex); }
    }

    private static List<String> fromJsonList(String s) {
        try { return JSON.readValue(s, new TypeReference<List<String>>() { }); } catch (JsonProcessingException ex) { throw new IllegalStateException("Malformed policy snapshot", ex); }
    }
}
