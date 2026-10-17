package in.gov.jci.hrms.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read/write access to the JCI Leave Policy configuration (V118): effective-dated category rules, evidence requirements, combination allow-lists,
 * application evidence, and the authoritative PIMS facts a rule needs. Plain SQL on purpose: the rule tables are configuration, not domain aggregates.
 */
@Repository
public class LeavePolicyRepository {
    public record Rule(long id, long leaveTypeId, String employmentCategory, boolean strictCategory, int version, LocalDate effectiveFrom, LocalDate effectiveTo,
                       String genderRequired, Integer minServiceMonths, Integer maxAgeYears, Integer maxChildrenBeforeEvent, Integer childMaxAgeYears, Integer childMaxAgeMonthsAtEvent,
                       Integer minSpellDays, Integer maxSpellDays, Integer minSpellMonths, Integer maxSpellMonths, boolean maxSpellExceptionAllowed,
                       BigDecimal annualLimitDays, BigDecimal careerLimitDays, Integer maxSpellsPerYear, Integer maxSpellsCareer, Integer minAdvanceDays, String advanceWaiverFlag,
                       String eventDateField, Integer windowBeforeEventDays, Integer windowAfterEventDays, Integer windowAfterEventMonths, String requiresNoBalanceOf,
                       boolean noSuspensionOrProceedings, String holidayTreatment, String accountingMode, String payConsequence, String entitlementMode, BigDecimal entitlementDays,
                       boolean advanceEnjoymentAllowed, String authorityRoleCode, boolean authorityConfirmed, boolean requiresPersonnelClearance, boolean serviceBookEvent,
                       boolean fitnessCertificateRequired, boolean countsForIncrement, String extraParams, String sourceClause) { }

    public record EvidenceRequirement(long id, long ruleId, String evidenceType, String description, String requiredAt, String waivedByDetail, String requiredWhenDetail) { }

    public record Evidence(long id, long applicationId, String evidenceType, long documentId, long submittedBy, String verificationStatus, Long verifiedBy, String remarks) { }

    public record Spell(long id, LocalDate start, LocalDate end, BigDecimal days, String status) { }

    private static Integer i(ResultSet rs, String c) throws SQLException { int v = rs.getInt(c); return rs.wasNull() ? null : v; }
    private static final RowMapper<Rule> RULE = (rs, n) -> new Rule(rs.getLong("id"), rs.getLong("leave_type_id"), rs.getString("employment_category"), rs.getBoolean("strict_category"),
            rs.getInt("version"), rs.getDate("effective_from").toLocalDate(), rs.getDate("effective_to") == null ? null : rs.getDate("effective_to").toLocalDate(),
            rs.getString("gender_required"), i(rs, "min_service_months"), i(rs, "max_age_years"), i(rs, "max_children_before_event"), i(rs, "child_max_age_years"), i(rs, "child_max_age_months_at_event"),
            i(rs, "min_spell_days"), i(rs, "max_spell_days"), i(rs, "min_spell_months"), i(rs, "max_spell_months"), rs.getBoolean("max_spell_exception_allowed"),
            rs.getBigDecimal("annual_limit_days"), rs.getBigDecimal("career_limit_days"), i(rs, "max_spells_per_year"), i(rs, "max_spells_career"), i(rs, "min_advance_days"), rs.getString("advance_waiver_flag"),
            rs.getString("event_date_field"), i(rs, "window_before_event_days"), i(rs, "window_after_event_days"), i(rs, "window_after_event_months"), rs.getString("requires_no_balance_of"),
            rs.getBoolean("no_suspension_or_proceedings"), rs.getString("holiday_treatment"), rs.getString("accounting_mode"), rs.getString("pay_consequence"), rs.getString("entitlement_mode"),
            rs.getBigDecimal("entitlement_days"), rs.getBoolean("advance_enjoyment_allowed"), rs.getString("authority_role_code"), rs.getBoolean("authority_confirmed"),
            rs.getBoolean("requires_personnel_clearance"), rs.getBoolean("service_book_event"), rs.getBoolean("fitness_certificate_required"), rs.getBoolean("counts_for_increment"),
            rs.getString("extra_params"), rs.getString("source_clause"));

    private final JdbcTemplate jdbc;

    public LeavePolicyRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    // ---- configuration ----------------------------------------------------------------------------------------------------------------------------

    /** Every ACTIVE rule of the leave type that is effective on the date, newest version first. */
    public List<Rule> effectiveRules(long leaveTypeId, LocalDate on) {
        return jdbc.query("SELECT * FROM leave_category_rules WHERE leave_type_id = ? AND status = 'ACTIVE' AND effective_from <= ? AND (effective_to IS NULL OR effective_to >= ?) ORDER BY version DESC, id DESC",
                RULE, leaveTypeId, java.sql.Date.valueOf(on), java.sql.Date.valueOf(on));
    }

    /**
     * The rule of exactly this employment category (null = the category-less rule) that governs the date, through the SAME effective-date / ACTIVE / newest-version selection as
     * {@link #effectiveRules}. Gate B administration reads "current" through this so no second resolution path exists.
     */
    public Optional<Rule> resolveForCategory(long leaveTypeId, String employmentCategory, LocalDate on) {
        return effectiveRules(leaveTypeId, on).stream().filter(r -> java.util.Objects.equals(r.employmentCategory(), employmentCategory)).findFirst();
    }

    public Optional<Rule> findRule(long ruleId) {
        return jdbc.query("SELECT * FROM leave_category_rules WHERE id = ?", RULE, ruleId).stream().findFirst();
    }

    public List<EvidenceRequirement> evidenceRequirements(long ruleId) {
        return jdbc.query("SELECT * FROM leave_category_evidence_requirements WHERE rule_id = ? ORDER BY id",
                (rs, n) -> new EvidenceRequirement(rs.getLong("id"), rs.getLong("rule_id"), rs.getString("evidence_type"), rs.getString("description"), rs.getString("required_at"),
                        rs.getString("waived_by_detail"), rs.getString("required_when_detail")), ruleId);
    }

    /** Leave type ids this type may be combined (adjacent) with; empty = no restriction. */
    public Set<Long> combinationAllowlist(long leaveTypeId) {
        return Set.copyOf(jdbc.queryForList("SELECT allowed_with_type_id FROM leave_combination_allowlist WHERE leave_type_id = ?", Long.class, leaveTypeId));
    }

    public record TypeRow(long id, String code, String name) { }

    /** Active leave types (id, code, name) in code order. */
    public List<TypeRow> activeLeaveTypes() {
        return jdbc.query("SELECT id, code, name FROM leave_types WHERE deleted_at IS NULL AND is_active ORDER BY name", (rs, n) -> new TypeRow(rs.getLong(1), rs.getString(2), rs.getString(3)));
    }

    // ---- PIMS facts ---------------------------------------------------------------------------------------------------------------------------------

    public record CategoryFacts(String category, LocalDate contractStart, LocalDate contractEnd) { }

    public Optional<CategoryFacts> categoryFacts(long employeeId) {
        return jdbc.query("SELECT employment_category, contract_start_date, contract_end_date FROM employee_employment_categories WHERE employee_id = ? AND deleted_at IS NULL AND is_active ORDER BY id DESC LIMIT 1",
                (rs, n) -> new CategoryFacts(rs.getString(1), rs.getDate(2) == null ? null : rs.getDate(2).toLocalDate(), rs.getDate(3) == null ? null : rs.getDate(3).toLocalDate()), employeeId).stream().findFirst();
    }

    /** Dates of birth of the employee's recorded children (PIMS employee_dependents SON / DAUGHTER rows), keyed by dependent id. */
    public record Child(long id, LocalDate dateOfBirth) { }
    public List<Child> children(long employeeId) {
        return jdbc.query("SELECT id, date_of_birth FROM employee_dependents WHERE employee_id = ? AND deleted_at IS NULL AND relationship IN ('SON','DAUGHTER')",
                (rs, n) -> new Child(rs.getLong(1), rs.getDate(2) == null ? null : rs.getDate(2).toLocalDate()), employeeId);
    }

    public boolean hasOpenDisciplinaryProceedings(long employeeId) {
        return count("SELECT count(*) FROM disciplinary_cases WHERE employee_id = ? AND NOT is_deleted AND status IN ('INITIATED','CHARGE_SHEET_ISSUED','INQUIRY_IN_PROGRESS','REPORT_SUBMITTED')", employeeId) > 0;
    }

    public boolean underSuspension(long employeeId) {
        return count("SELECT count(*) FROM employee_suspension_records WHERE employee_id = ? AND status = 'UNDER_SUSPENSION'", employeeId) > 0;
    }

    /** Minutes worked on the date and its attendance classification (Casual Compensatory Leave evidence). */
    public record Worked(Integer minutes, String detailStatus) { }
    public Optional<Worked> worked(long employeeId, LocalDate date) {
        return jdbc.query("SELECT total_work_minutes, detail_status FROM daily_attendance WHERE employee_id = ? AND attendance_date = ?",
                (rs, n) -> new Worked(i(rs, "total_work_minutes"), rs.getString("detail_status")), employeeId, java.sql.Date.valueOf(date)).stream().findFirst();
    }

    /** Latest leave-balance row (available = credited - used - reserved) of the type - EL / HPL 'no balance at credit' checks. */
    public BigDecimal latestAvailable(long employeeId, String leaveTypeCode) {
        List<BigDecimal> rows = jdbc.queryForList("SELECT b.credited_days - b.used_days - b.reserved_days FROM leave_balances b JOIN leave_types t ON t.id = b.leave_type_id WHERE b.employee_id = ? AND t.code = ? AND t.deleted_at IS NULL ORDER BY b.year DESC LIMIT 1",
                BigDecimal.class, employeeId, leaveTypeCode);
        return rows.isEmpty() ? BigDecimal.ZERO : rows.get(0);
    }

    // ---- usage of a leave type (approved + pending) ----------------------------------------------------------------------------------------------

    public BigDecimal sumDays(long employeeId, long leaveTypeId, LocalDate fromStart, LocalDate toStart, Long excludeApplicationId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(total_days), 0) FROM leave_applications WHERE employee_id = ? AND leave_type_id = ? AND deleted_at IS NULL AND status IN ('PENDING_APPROVAL','APPROVED') AND start_date BETWEEN ? AND ? AND (?::bigint IS NULL OR id <> ?)",
                BigDecimal.class, employeeId, leaveTypeId, java.sql.Date.valueOf(fromStart), java.sql.Date.valueOf(toStart), excludeApplicationId, excludeApplicationId);
    }

    public List<Spell> spells(long employeeId, long leaveTypeId, Long excludeApplicationId) {
        return jdbc.query("SELECT id, start_date, end_date, total_days, status FROM leave_applications WHERE employee_id = ? AND leave_type_id = ? AND deleted_at IS NULL AND status IN ('PENDING_APPROVAL','APPROVED') AND (?::bigint IS NULL OR id <> ?) ORDER BY start_date",
                (rs, n) -> new Spell(rs.getLong(1), rs.getDate(2).toLocalDate(), rs.getDate(3).toLocalDate(), rs.getBigDecimal(4), rs.getString(5)), employeeId, leaveTypeId, excludeApplicationId, excludeApplicationId);
    }

    /** Days of ANY other approved leave application inside [from, to] (gap coverage when two spells of a leave are chained through other leave). */
    public boolean coveredByOtherApprovedLeave(long employeeId, long excludeLeaveTypeId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return true;
        java.util.Set<LocalDate> covered = new java.util.HashSet<>();
        jdbc.query("SELECT start_date, end_date FROM leave_applications WHERE employee_id = ? AND leave_type_id <> ? AND deleted_at IS NULL AND status = 'APPROVED' AND start_date <= ? AND end_date >= ?",
                rs -> { for (LocalDate d = rs.getDate(1).toLocalDate(); !d.isAfter(rs.getDate(2).toLocalDate()); d = d.plusDays(1)) covered.add(d); },
                employeeId, excludeLeaveTypeId, java.sql.Date.valueOf(to), java.sql.Date.valueOf(from));
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (!covered.contains(d)) return false;
        return true;
    }

    /** Number of live (pending / approved) applications of the type that already use the same event date (one Casual Compensatory Leave per worked date). */
    public int countByEventDate(long employeeId, long leaveTypeId, String field, String value, Long excludeApplicationId) {
        return count("SELECT count(*) FROM leave_applications WHERE employee_id = ? AND leave_type_id = ? AND deleted_at IS NULL AND status IN ('PENDING_APPROVAL','APPROVED') AND category_details ->> ? = ? AND (?::bigint IS NULL OR id <> ?)",
                employeeId, leaveTypeId, field, value, excludeApplicationId, excludeApplicationId);
    }

    /** Days already used or reserved in the other calendar years' rows of the type (cumulative entitlements such as contractual leave carry across years). */
    public BigDecimal consumedInOtherYears(long employeeId, long leaveTypeId, int year) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(used_days + reserved_days), 0) FROM leave_balances WHERE employee_id = ? AND leave_type_id = ? AND year <> ?", BigDecimal.class, employeeId, leaveTypeId, year);
    }

    /** Gazetted holidays inside the range (working-day counts). */
    public java.util.Set<LocalDate> gazettedHolidays(LocalDate from, LocalDate to) {
        return new java.util.HashSet<>(jdbc.query("SELECT holiday_date FROM holidays WHERE holiday_date BETWEEN ? AND ? AND holiday_type = 'GAZETTED' AND deleted_at IS NULL",
                (rs, n) -> rs.getDate(1).toLocalDate(), java.sql.Date.valueOf(from), java.sql.Date.valueOf(to)));
    }

    /** Days of live applications of the type in the calendar year whose category detail {@code key} equals {@code value} (per-ground annual usage of Special Casual Leave). */
    public BigDecimal sumDaysByDetail(long employeeId, long leaveTypeId, String key, String value, LocalDate fromStart, LocalDate toStart, Long excludeApplicationId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(total_days), 0) FROM leave_applications WHERE employee_id = ? AND leave_type_id = ? AND deleted_at IS NULL AND status IN ('PENDING_APPROVAL','APPROVED') AND category_details ->> ? = ? AND start_date BETWEEN ? AND ? AND (?::bigint IS NULL OR id <> ?)",
                BigDecimal.class, employeeId, leaveTypeId, key, value, java.sql.Date.valueOf(fromStart), java.sql.Date.valueOf(toStart), excludeApplicationId, excludeApplicationId);
    }

    /** Authoritative cadre of the employee (grade-scale master: BOARD / EXECUTIVE / STAFF): the employment-category scale code first (contractual / outsourced), else the designation's grade scale. */
    public Optional<String> gradeCadre(long employeeId) {
        return jdbc.query("SELECT COALESCE(g2.cadre, g1.cadre) FROM employees e LEFT JOIN designations d ON d.id = e.designation_id LEFT JOIN grade_scale_master g1 ON g1.id = d.grade_scale_id "
                + "LEFT JOIN employee_employment_categories c ON c.employee_id = e.id AND c.deleted_at IS NULL AND c.is_active LEFT JOIN grade_scale_master g2 ON g2.scale_code = c.scale_code WHERE e.id = ?",
                (rs, n) -> rs.getString(1), employeeId).stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /** True when a VERIFIED PWBD certificate is on the employee's PIMS document record (there is no employee-level disability flag). */
    public boolean hasVerifiedPwbdCertificate(long employeeId) {
        return count("SELECT count(*) FROM employee_documents WHERE employee_id = ? AND document_category = 'PWBD_CERT' AND is_verified", employeeId) > 0;
    }

    /** The compensating ledger entry that reverses a debit (null when none). */
    public Long reversalEntryOf(long originalEntryId) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM leave_ledger_entries WHERE reversal_of_entry_id = ?", Long.class, originalEntryId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /** Distinct values of a category-detail key across the employee's live (pending / approved) applications of the type - e.g. the children Child Care Leave was taken for. */
    public List<String> distinctDetailValues(long employeeId, long leaveTypeId, String key, Long excludeApplicationId) {
        return jdbc.queryForList("SELECT DISTINCT category_details ->> ? FROM leave_applications WHERE employee_id = ? AND leave_type_id = ? AND deleted_at IS NULL AND status IN ('PENDING_APPROVAL','APPROVED') AND category_details ->> ? IS NOT NULL AND (?::bigint IS NULL OR id <> ?)",
                String.class, key, employeeId, leaveTypeId, key, excludeApplicationId, excludeApplicationId);
    }

    /** True when an approved / pending EL application with the 'preparatoryToRetirement' flag touches the period (LND is not admissible then). */
    public boolean preparatoryToRetirementElOverlaps(long employeeId, LocalDate from, LocalDate to) {
        return count("SELECT count(*) FROM leave_applications a JOIN leave_types t ON t.id = a.leave_type_id WHERE a.employee_id = ? AND t.code = 'EL' AND a.deleted_at IS NULL AND a.status IN ('PENDING_APPROVAL','APPROVED') AND a.category_details ->> 'preparatoryToRetirement' = 'true' AND a.start_date <= ? AND a.end_date >= ?",
                employeeId, java.sql.Date.valueOf(to), java.sql.Date.valueOf(from)) > 0;
    }

    /** Whether an active voluntary-retirement notice period (exit clearance request) covers the date. */
    public boolean inVoluntaryRetirementNotice(long employeeId, LocalDate date) {
        return count("SELECT count(*) FROM exit_clearance_requests WHERE employee_id = ? AND separation_type = 'VRS' AND status IN ('INITIATED','CLEARANCE_IN_PROGRESS','CLEARANCES_COMPLETED') AND initiated_date <= ?",
                employeeId, java.sql.Date.valueOf(date)) > 0;
    }

    public record CategoryRegisterRow(String code, String name, String accountingMode, String payConsequence, int draft, int pending, int approved, int rejected, int cancelled, java.math.BigDecimal approvedDays) { }

    /** Category-wise register of the year (by the year the leave starts): applications by status, sanctioned days, and the accounting / pay consequence they carry. */
    public List<CategoryRegisterRow> categoryRegister(int year) {
        return jdbc.query("SELECT t.code, t.name, COALESCE(a.accounting_mode, 'BALANCE') AS accounting_mode, a.pay_consequence, "
                + "COUNT(*) FILTER (WHERE a.status = 'DRAFT') AS draft, COUNT(*) FILTER (WHERE a.status = 'PENDING_APPROVAL') AS pending, COUNT(*) FILTER (WHERE a.status = 'APPROVED') AS approved, "
                + "COUNT(*) FILTER (WHERE a.status = 'REJECTED') AS rejected, COUNT(*) FILTER (WHERE a.status = 'CANCELLED') AS cancelled, COALESCE(SUM(a.total_days) FILTER (WHERE a.status = 'APPROVED'), 0) AS approved_days "
                + "FROM leave_applications a JOIN leave_types t ON t.id = a.leave_type_id WHERE a.deleted_at IS NULL AND EXTRACT(YEAR FROM a.start_date) = ? "
                + "GROUP BY t.code, t.name, a.accounting_mode, a.pay_consequence ORDER BY t.code",
                (rs, n) -> new CategoryRegisterRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9), rs.getBigDecimal(10)), year);
    }

    // ---- evidence -----------------------------------------------------------------------------------------------------------------------------------

    public List<Evidence> evidence(long applicationId) {
        return jdbc.query("SELECT id, application_id, evidence_type, document_id, submitted_by, verification_status, verified_by, verification_remarks FROM leave_application_evidence WHERE application_id = ? ORDER BY id",
                (rs, n) -> new Evidence(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getLong(5), rs.getString(6), rs.getObject(7) == null ? null : rs.getLong(7), rs.getString(8)), applicationId);
    }

    /** Idempotent: the same (application, type, document) is one row. */
    public boolean insertEvidence(long applicationId, String type, long documentId, long submittedBy) {
        return jdbc.update("INSERT INTO leave_application_evidence (application_id, evidence_type, document_id, submitted_by) VALUES (?, ?, ?, ?) ON CONFLICT (application_id, evidence_type, document_id) DO NOTHING",
                applicationId, type, documentId, submittedBy) == 1;
    }

    public int decideEvidence(long evidenceId, boolean approved, long verifiedBy, String remarks) {
        return jdbc.update("UPDATE leave_application_evidence SET verification_status = ?, verified_by = ?, verified_at = now(), verification_remarks = ? WHERE id = ? AND verification_status = 'PENDING'",
                approved ? "VERIFIED" : "REJECTED", verifiedBy, remarks, evidenceId);
    }

    public Optional<Evidence> evidenceById(long evidenceId) {
        return jdbc.query("SELECT id, application_id, evidence_type, document_id, submitted_by, verification_status, verified_by, verification_remarks FROM leave_application_evidence WHERE id = ?",
                (rs, n) -> new Evidence(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getLong(5), rs.getString(6), rs.getObject(7) == null ? null : rs.getLong(7), rs.getString(8)), evidenceId).stream().findFirst();
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
