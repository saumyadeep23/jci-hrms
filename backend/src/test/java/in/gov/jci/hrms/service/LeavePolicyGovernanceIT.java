package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.GovernanceViolation;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.ProposalRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Gate B: controlled Rules & Configuration administration over the V118 rule table, against the isolated PostgreSQL. Every rule, leave type and employee is SYNTHETIC (a throw-away leave
 * type per test) - no genuine policy row and no genuine employee is ever proposed against, approved or retired. Rule resolution is proven by date (no sleeping).
 */
@SpringBootTest
class LeavePolicyGovernanceIT extends LeavePolicyFixture {
    private static final LocalDate FUTURE = LocalDate.of(2041, 6, 3);             // a Monday, far beyond "today" of any run
    private static final LocalDate START_V1 = LocalDate.of(2041, 4, 1);           // before FUTURE
    @Autowired LeavePolicyGovernanceService governance; @Autowired LeavePolicyRepository policyRepo;
    private String code, key; private long typeId, v1; private Employee maker, checker;

    @BeforeEach void governanceSetup() {
        code = "GB" + seq; key = code + ":REGULAR";
        typeId = jdbc.queryForObject("INSERT INTO leave_types (code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active) VALUES (?, ?, 0.0, NULL, false, NULL, true) RETURNING id",
                Long.class, code, "Gate B synthetic " + code);
        jdbc.update("INSERT INTO leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (?, 'REGULAR')", typeId);
        v1 = jdbc.queryForObject("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, min_service_months, min_spell_days, max_spell_days, "
                + "annual_limit_days, career_limit_days, max_spells_per_year, holiday_treatment, accounting_mode, pay_consequence, source_clause) VALUES (?, 'REGULAR', false, 1, DATE '2000-01-01', 'ACTIVE', 12, 1, 5, 30, 300, 6, "
                + "'COUNT_ALL', 'NON_DEBIT', 'PAID', 'Gate B synthetic rule') RETURNING id", Long.class, typeId);
        jdbc.update("INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at) VALUES (?, 'SYNTHETIC_PROOF', 'Synthetic proof', 'RESUMPTION')", v1);
        maker = regular("GBM", Gender.MALE); checker = regular("GBC", Gender.FEMALE);
    }

    @AfterEach void governanceCleanup() {
        governance.setClock(Clock.system(LeavePolicyService.IST));
        jdbc.update("UPDATE leave_category_rules SET status = 'RETIRED' WHERE leave_type_id = ?", typeId);      // lifecycle move only (history is never deleted)
        jdbc.update("UPDATE leave_types SET is_active = false WHERE id = ?", typeId);
    }

    private static Map<String, BigDecimal> change(String param, String value) { return Map.of(param, new BigDecimal(value)); }
    private ProposalRequest request(Map<String, BigDecimal> changes, LocalDate effective) { return new ProposalRequest(key, changes, effective, "Circular revises the spell limit", "JCI/HR/CIR/2041/07"); }
    private ProposalRequest spell(String days) { return request(change("MAX_SPELL_DAYS", days), FUTURE); }
    private LeavePolicyGovernanceService.ProposalView propose(String days) { return governance.propose(spell(days), maker.getId()); }
    private LeavePolicyGovernanceService.ProposalView approved(String days) { return governance.approve(propose(days).proposalRef(), checker.getId(), "approved in test"); }
    private long ruleId(int version) { return jdbc.queryForObject("SELECT id FROM leave_category_rules WHERE leave_type_id = ? AND version = ?", Long.class, typeId, version); }
    private int rules() { return count("SELECT count(*) FROM leave_category_rules WHERE leave_type_id = ?", typeId); }
    private void violates(Runnable r, String code) { assertThatThrownBy(r::run).isInstanceOf(GovernanceViolation.class).hasMessageContaining(code); }

    // ---- B01 / B02: classification and protected invariants --------------------------------------------------------------------------------------

    @Test void b01_theInventoryDistinguishesGovernedConfigurationFromProtectedInvariants() {
        var entries = LeavePolicyGovernanceCatalog.entries();
        assertThat(entries).extracting(LeavePolicyGovernanceCatalog.Entry::category).contains(LeavePolicyGovernanceCatalog.Category.values());
        assertThat(entries).filteredOn(LeavePolicyGovernanceCatalog.Entry::editable).isNotEmpty()
                .allSatisfy(e -> { assertThat(e.category()).isEqualTo(LeavePolicyGovernanceCatalog.Category.GOVERNED_CONFIGURATION); assertThat(e.disposition()).isEqualTo(LeavePolicyGovernanceCatalog.Disposition.CONFIGURABLE_NOW); });
        assertThat(entries).filteredOn(e -> e.category() == LeavePolicyGovernanceCatalog.Category.CODE_INVARIANT).isNotEmpty().allSatisfy(e -> assertThat(e.editable()).isFalse());
        assertThat(entries).filteredOn(e -> e.category() != LeavePolicyGovernanceCatalog.Category.GOVERNED_CONFIGURATION).allSatisfy(e -> assertThat(e.editable()).isFalse());
        assertThat(entries).extracting(LeavePolicyGovernanceCatalog.Entry::key).doesNotHaveDuplicates().contains("APPEND_ONLY_LEDGER", "UNKNOWN_IS_NOT_ZERO", "MAKER_CHECKER_SEPARATION", "NO_HPL_ACCUMULATION_CEILING");
        assertThat(LeavePolicyGovernanceCatalog.entry("CL_ANNUAL_ENTITLEMENT")).get().satisfies(e -> { assertThat(e.editable()).isFalse(); assertThat(e.businessConfirmationRequired()).isTrue(); });
        assertThat(LeavePolicyGovernanceCatalog.parameters()).extracting(LeavePolicyGovernanceCatalog.Parameter::key).doesNotContain("EL_PERMANENT_CEILING", "CL_ANNUAL_ENTITLEMENT");
    }

    @Test void b02_aCodeInvariantOrReadOnlyValueOrUnknownSettingCanNotBeProposed() {
        int proposals = count("SELECT count(*) FROM leave_policy_change_proposals");
        violates(() -> governance.propose(request(change("APPEND_ONLY_LEDGER", "0"), FUTURE), maker.getId()), "CODE_INVARIANT_NOT_EDITABLE");
        violates(() -> governance.propose(request(change("UNKNOWN_IS_NOT_ZERO", "1"), FUTURE), maker.getId()), "CODE_INVARIANT_NOT_EDITABLE");
        violates(() -> governance.propose(request(change("EL_PERMANENT_CEILING", "400"), FUTURE), maker.getId()), "PARAMETER_NOT_EDITABLE");
        violates(() -> governance.propose(request(change("CL_ANNUAL_ENTITLEMENT", "12"), FUTURE), maker.getId()), "PARAMETER_NOT_EDITABLE");
        violates(() -> governance.propose(request(change("EXECUTE_THIS_FORMULA", "1"), FUTURE), maker.getId()), "UNSUPPORTED_PARAMETER");
        assertThat(count("SELECT count(*) FROM leave_policy_change_proposals")).as("nothing persisted").isEqualTo(proposals);
        assertThat(rules()).isEqualTo(1);
    }

    // ---- B03 / B05 / B06: maker proposes, checker (never the maker) approves ---------------------------------------------------------------------

    @Test void b03_aValidProposalIsRecordedAndDoesNotTouchTheRuleTable() {
        var p = propose("3");
        assertThat(p.proposalRef()).startsWith("LPC-");
        assertThat(p.status()).isEqualTo("PROPOSED");
        assertThat(p.baseVersion()).isEqualTo(1); assertThat(p.proposedVersion()).isEqualTo(2);
        assertThat(p.changes()).singleElement().satisfies(c -> { assertThat(c.key()).isEqualTo("MAX_SPELL_DAYS"); assertThat(c.currentValue()).isEqualByComparingTo("5"); assertThat(c.proposedValue()).isEqualByComparingTo("3"); });
        assertThat(p.proposedBy()).isEqualTo(maker.getEmployeeCode()); assertThat(p.decidedBy()).isNull(); assertThat(p.resultingVersion()).isNull();
        assertThat(rules()).as("a proposal is not a rule").isEqualTo(1);
    }

    @Test void b05_theMakerCanNotApproveOrRejectTheirOwnProposal_serviceAndDatabase() {
        String ref = propose("3").proposalRef();
        assertThatThrownBy(() -> governance.approve(ref, maker.getId(), "self")).isInstanceOf(AccessDeniedException.class).hasMessageContaining("SELF_APPROVAL_FORBIDDEN");
        assertThatThrownBy(() -> governance.reject(ref, maker.getId(), "self")).isInstanceOf(AccessDeniedException.class).hasMessageContaining("SELF_APPROVAL_FORBIDDEN");
        assertThat(governance.proposal(ref).status()).isEqualTo("PROPOSED");
        assertThat(rules()).isEqualTo(1);
        // defence in depth: even a direct write cannot record the maker as their own checker
        assertThatThrownBy(() -> jdbc.update("UPDATE leave_policy_change_proposals SET status = 'REJECTED', checker_employee_id = maker_employee_id, decided_at = now(), decision_remarks = 'x' WHERE proposal_ref = ?", ref))
                .hasMessageContaining("ck_lpcp_maker_checker");
    }

    @Test void b06_anIndependentCheckerApprovalCreatesTheNewVersionAndClosesThePreviousOne() {
        var done = approved("3");
        assertThat(done.status()).isEqualTo("APPROVED"); assertThat(done.decidedBy()).isEqualTo(checker.getEmployeeCode()); assertThat(done.proposedBy()).isEqualTo(maker.getEmployeeCode());
        assertThat(done.resultingVersion()).isEqualTo(2);
        assertThat(rules()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT max_spell_days FROM leave_category_rules WHERE id = ?", Integer.class, ruleId(2))).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT effective_from FROM leave_category_rules WHERE id = ?", java.sql.Date.class, ruleId(2)).toLocalDate()).isEqualTo(FUTURE);
        assertThat(jdbc.queryForObject("SELECT effective_to FROM leave_category_rules WHERE id = ?", java.sql.Date.class, ruleId(1)).toLocalDate()).as("previous head closed the day before").isEqualTo(FUTURE.minusDays(1));
        assertThat(jdbc.queryForObject("SELECT max_spell_days FROM leave_category_rules WHERE id = ?", Integer.class, ruleId(1))).as("history not edited").isEqualTo(5);
        assertThat(count("SELECT count(*) FROM leave_category_evidence_requirements WHERE rule_id = ?", ruleId(2))).as("evidence requirements carried into the new version").isEqualTo(1);
        // every non-governed column is carried over unchanged
        assertThat(count("SELECT count(*) FROM leave_category_rules a JOIN leave_category_rules b ON b.leave_type_id = a.leave_type_id AND b.version = 2 WHERE a.id = ? AND a.accounting_mode = b.accounting_mode "
                + "AND a.pay_consequence = b.pay_consequence AND a.min_service_months = b.min_service_months AND a.annual_limit_days = b.annual_limit_days AND a.source_clause = b.source_clause", ruleId(1))).isEqualTo(1);
    }

    // ---- B08: rejection ------------------------------------------------------------------------------------------------------------------------

    @Test void b08_aRejectedProposalNeverAffectsTheActiveConfiguration_andCanNotBeDecidedAgain() {
        String ref = propose("2").proposalRef();
        violates(() -> governance.reject(ref, checker.getId(), " "), "REMARKS_REQUIRED");
        var rejected = governance.reject(ref, checker.getId(), "Not authorised by the circular");
        assertThat(rejected.status()).isEqualTo("REJECTED"); assertThat(rejected.decisionRemarks()).isEqualTo("Not authorised by the circular"); assertThat(rejected.resultingVersion()).isNull();
        assertThat(rules()).isEqualTo(1);
        assertThat(policyRepo.resolveForCategory(typeId, "REGULAR", FUTURE.plusYears(1))).get().extracting(r -> r.maxSpellDays()).isEqualTo(5);
        violates(() -> governance.approve(ref, checker.getId(), "late"), "INVALID_STATUS_TRANSITION");
        violates(() -> governance.reject(ref, checker.getId(), "again"), "INVALID_STATUS_TRANSITION");
        assertThat(governance.proposal(ref).status()).isEqualTo("REJECTED");
        propose("4");                                                                                                       // a rejection frees the key for a new proposal
    }

    // ---- B09 / B10 / B11 / B23: future-effective, deterministic resolution, history, current / future views ---------------------------------------

    @Test void b09_b10_b11_b23_anApprovedFutureVersionDoesNotChangeTodayAndGovernsFromItsEffectiveDate() {
        approved("3");
        long r1 = ruleId(1), r2 = ruleId(2);
        LocalDate today = LocalDate.now(LeavePolicyService.IST);
        assertThat(policyRepo.resolveForCategory(typeId, "REGULAR", today)).get().extracting(r -> r.id()).as("today: version 1").isEqualTo(r1);
        assertThat(policyRepo.resolveForCategory(typeId, "REGULAR", FUTURE.minusDays(1))).get().extracting(r -> r.id()).as("the day before: version 1").isEqualTo(r1);
        assertThat(policyRepo.resolveForCategory(typeId, "REGULAR", FUTURE)).get().extracting(r -> r.id()).as("on the effective date: version 2").isEqualTo(r2);
        assertThat(policyRepo.resolveForCategory(typeId, "REGULAR", FUTURE.plusYears(3))).get().extracting(r -> r.id()).isEqualTo(r2);
        // the same resolver decides what the engine uses for a NEW application on each side of the date
        assertThat(policyRepo.effectiveRules(typeId, FUTURE.minusDays(1))).extracting(r -> r.id()).containsExactly(r1);
        assertThat(policyRepo.effectiveRules(typeId, FUTURE)).extracting(r -> r.id()).containsExactly(r2);

        var view = governance.rule(key);
        assertThat(view.current().version()).isEqualTo(1); assertThat(view.current().lifecycle()).isEqualTo("ACTIVE");
        assertThat(view.future()).singleElement().satisfies(f -> { assertThat(f.version()).isEqualTo(2); assertThat(f.lifecycle()).isEqualTo("FUTURE_EFFECTIVE"); assertThat(f.effectiveFrom()).isEqualTo(FUTURE); });
        assertThat(governance.future(key)).extracting(LeavePolicyGovernanceService.RuleVersionView::version).containsExactly(2);
        var history = governance.versions(key);
        assertThat(history).extracting(LeavePolicyGovernanceService.RuleVersionView::version).containsExactly(1, 2);
        assertThat(history.get(0).effectiveTo()).isEqualTo(FUTURE.minusDays(1)); assertThat(history.get(1).proposalRef()).startsWith("LPC-"); assertThat(history.get(1).approvedBy()).isEqualTo(checker.getEmployeeCode());
        assertThat(history.get(0).origin()).as("a version written outside the governed process is reported as such").isEqualTo("MIGRATION_SEED"); assertThat(history.get(1).origin()).isEqualTo("GOVERNED_CHANGE");
        assertThat(governance.version(key, 1).parameters()).filteredOn(p -> p.key().equals("MAX_SPELL_DAYS")).singleElement().satisfies(p -> assertThat(p.value()).isEqualByComparingTo("5"));
        assertThat(governance.version(key, 2).parameters()).filteredOn(p -> p.key().equals("MAX_SPELL_DAYS")).singleElement().satisfies(p -> assertThat(p.value()).isEqualByComparingTo("3"));
        violates(() -> governance.version(key, 9), "RULE_VERSION_NOT_FOUND");
        assertThat(governance.rules()).filteredOn(r -> r.ruleKey().equals(key)).hasSize(1);

        // the business date is the only clock: on the effective date the SAME read model reports version 2 as current and nothing as future
        governance.setClock(Clock.fixed(FUTURE.atStartOfDay(LeavePolicyService.IST).toInstant(), LeavePolicyService.IST));
        var later = governance.rule(key);
        assertThat(later.current().version()).isEqualTo(2); assertThat(later.future()).isEmpty();
        assertThat(governance.versions(key).get(0).lifecycle()).as("version 1 is history now").isEqualTo("RETIRED");
    }

    // ---- B12 / B13 / B14: historical transactions are bound to their version and are never recalculated ------------------------------------------------

    @Test void b12_b13_b14_historicalApplicationsKeepTheirRuleVersionAndNewOnesResolveByDate() {
        Employee e = regular("GBH", Gender.MALE);
        Long a1 = create(e, code, START_V1, START_V1.plusDays(3), details());                                    // 4 days under version 1 (max 5)
        var before = jdbc.queryForMap("SELECT policy_rule_id, total_days, policy_snapshot::text AS snapshot, status FROM leave_applications WHERE id = ?", a1);
        assertThat(((Number) before.get("policy_rule_id")).longValue()).isEqualTo(v1);
        int ledgerBefore = count("SELECT count(*) FROM leave_ledger_entries WHERE employee_id = ?", e.getId());

        approved("3");                                                                                           // version 2: max 3 days from FUTURE

        var after = jdbc.queryForMap("SELECT policy_rule_id, total_days, policy_snapshot::text AS snapshot, status FROM leave_applications WHERE id = ?", a1);
        assertThat(after).as("B14: the historical application row is untouched").isEqualTo(before);
        assertThat(count("SELECT count(*) FROM leave_ledger_entries WHERE employee_id = ?", e.getId())).as("no ledger movement").isEqualTo(ledgerBefore);
        submit(a1);                                                                                              // still judged by version 1: 4 days is valid there
        assertThat(load(a1).getPolicyRuleId()).as("B12: reproducible under the rule it was created under").isEqualTo(v1);

        LocalDate beforeEffective = LocalDate.of(2041, 5, 13);                                                    // starts before version 2 takes effect: version 1, 5 days allowed
        Long a2 = create(e, code, beforeEffective, beforeEffective.plusDays(4), details());
        assertThat(load(a2).getPolicyRuleId()).isEqualTo(v1);

        LocalDate afterEffective = LocalDate.of(2041, 6, 10);                                                     // starts after: version 2 governs -> 4 days now exceeds the limit
        assertThatThrownBy(() -> create(e, code, afterEffective, afterEffective.plusDays(3), details())).isInstanceOf(LeavePolicyService.PolicyViolation.class)
                .hasMessageContaining("SPELL_EXCEEDS_MAXIMUM").hasMessageContaining("At most 3 days");
        Long a3 = create(e, code, afterEffective, afterEffective.plusDays(2), details());                        // 3 days is within version 2
        assertThat(load(a3).getPolicyRuleId()).as("B13: a new application after the date resolves under version 2").isEqualTo(ruleId(2));
        assertThat(load(a1).getPolicyRuleId()).isEqualTo(v1);
    }

    // ---- B15 / B16 / B18: overlap, duplicates, date range ---------------------------------------------------------------------------------------

    @Test void b15_anOverlappingActiveVersionBlocksFurtherChange_andTheDatabaseKeepsVersionsUnique() {
        jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, max_spell_days, holiday_treatment, accounting_mode, pay_consequence, source_clause) "
                + "VALUES (?, 'REGULAR', false, 2, DATE '2000-01-01', 'ACTIVE', 4, 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'out-of-band overlap')", typeId);
        violates(() -> governance.propose(spell("3"), maker.getId()), "OVERLAPPING_ACTIVE_VERSION");
        assertThat(governance.preview(spell("3")).issues()).extracting(LeavePolicyGovernanceService.Issue::code).contains("OVERLAPPING_ACTIVE_VERSION");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, holiday_treatment, accounting_mode, pay_consequence, source_clause) "
                + "VALUES (?, 'REGULAR', false, 2, DATE '2001-01-01', 'ACTIVE', 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'duplicate version')", typeId)).hasMessageContaining("uq_lcr_version");
        jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, holiday_treatment, accounting_mode, pay_consequence, source_clause) "
                + "VALUES (?, NULL, false, 1, DATE '2000-01-01', 'ACTIVE', 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'category-less')", typeId);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, holiday_treatment, accounting_mode, pay_consequence, source_clause) "
                + "VALUES (?, NULL, false, 1, DATE '2001-01-01', 'ACTIVE', 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'duplicate category-less version')", typeId)).hasMessageContaining("uq_lcr_version_any_category");
    }

    @Test void b16_aSecondOpenProposalForTheSameRuleIsRejected_serviceAndDatabase() {
        String ref = propose("3").proposalRef();
        violates(() -> governance.propose(spell("2"), maker.getId()), "OPEN_PROPOSAL_EXISTS");
        assertThat(governance.preview(spell("2")).issues()).extracting(LeavePolicyGovernanceService.Issue::code).contains("OPEN_PROPOSAL_EXISTS");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO leave_policy_change_proposals (proposal_ref, rule_key, leave_type_id, employment_category, base_rule_id, base_version, proposed_version, proposed_changes, previous_values, "
                + "effective_from, reason, reference, maker_employee_id) VALUES ('LPC-DUP-1', ?, ?, 'REGULAR', ?, 1, 2, '{}'::jsonb, '{}'::jsonb, DATE '2041-07-01', 'r', 'x', ?)", key, typeId, v1, maker.getId()))
                .hasMessageContaining("uq_lpcp");
        assertThat(governance.proposals("PROPOSED", key)).extracting(LeavePolicyGovernanceService.ProposalView::proposalRef).containsExactly(ref);
    }

    @Test void b17_negativeZeroImpossibleAndInconsistentValuesAreRejectedByTheServer() {
        violates(() -> governance.propose(spell("-1"), maker.getId()), "VALUE_NOT_POSITIVE");
        violates(() -> governance.propose(spell("0"), maker.getId()), "VALUE_NOT_POSITIVE");
        violates(() -> governance.propose(spell("99999"), maker.getId()), "VALUE_OUT_OF_RANGE");                 // impossible spell limit
        violates(() -> governance.propose(spell("2.5"), maker.getId()), "NOT_A_WHOLE_NUMBER");
        violates(() -> governance.propose(spell("5"), maker.getId()), "VALUE_UNCHANGED");
        violates(() -> governance.propose(request(change("MIN_SERVICE_MONTHS", "601"), FUTURE), maker.getId()), "VALUE_OUT_OF_RANGE");      // invalid service threshold
        violates(() -> governance.propose(request(change("ANNUAL_LIMIT_DAYS", "30.3"), FUTURE), maker.getId()), "NOT_A_HALF_DAY_MULTIPLE");
        violates(() -> governance.propose(request(change("ANNUAL_LIMIT_DAYS", "400"), FUTURE), maker.getId()), "VALUE_OUT_OF_RANGE");
        violates(() -> governance.propose(request(change("CAREER_LIMIT_DAYS", "20"), FUTURE), maker.getId()), "INVALID_LIMIT_RELATION");     // impossible ceiling: career < annual (30)
        violates(() -> governance.propose(request(change("MIN_SPELL_DAYS", "9"), FUTURE), maker.getId()), "INVALID_LIMIT_RELATION");        // minimum spell above the maximum (5)
        violates(() -> governance.propose(request(change("MAX_AGE_YEARS", "60"), FUTURE), maker.getId()), "PARAMETER_NOT_SET_ON_RULE");    // a limit cannot be introduced
        violates(() -> governance.propose(request(Map.of(), FUTURE), maker.getId()), "NO_CHANGES");
        violates(() -> governance.propose(new ProposalRequest(key, change("MAX_SPELL_DAYS", "3"), FUTURE, " ", "ref"), maker.getId()), "REASON_REQUIRED");
        violates(() -> governance.propose(new ProposalRequest(key, change("MAX_SPELL_DAYS", "3"), FUTURE, "why", null), maker.getId()), "REFERENCE_REQUIRED");
        assertThat(count("SELECT count(*) FROM leave_policy_change_proposals WHERE leave_type_id = ?", typeId)).isZero();
        // database defence in depth on the governed numbers
        assertThatThrownBy(() -> jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, max_spell_days, holiday_treatment, accounting_mode, pay_consequence, source_clause) "
                + "VALUES (?, 'CASUAL', false, 1, DATE '2000-01-01', 'ACTIVE', -3, 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'negative')", typeId)).hasMessageContaining("ck_lcr_governed_nonnegative");
    }

    @Test void b18_anInvalidOrRetrospectiveDateRangeIsRejected() {
        LocalDate today = LocalDate.now(LeavePolicyService.IST);
        violates(() -> governance.propose(request(change("MAX_SPELL_DAYS", "3"), null), maker.getId()), "EFFECTIVE_DATE_REQUIRED");
        violates(() -> governance.propose(request(change("MAX_SPELL_DAYS", "3"), today), maker.getId()), "EFFECTIVE_DATE_NOT_FUTURE");
        violates(() -> governance.propose(request(change("MAX_SPELL_DAYS", "3"), today.minusDays(400)), maker.getId()), "EFFECTIVE_DATE_NOT_FUTURE");     // retrospective mutation of history
        approved("3");
        violates(() -> governance.propose(request(change("MAX_SPELL_DAYS", "2"), FUTURE.minusDays(2)), maker.getId()), "EFFECTIVE_DATE_BEFORE_CURRENT_VERSION");
        violates(() -> governance.propose(request(change("MAX_SPELL_DAYS", "2"), FUTURE), maker.getId()), "EFFECTIVE_DATE_BEFORE_CURRENT_VERSION");
        assertThat(governance.propose(request(change("MAX_SPELL_DAYS", "2"), FUTURE.plusDays(1)), maker.getId()).proposedVersion()).as("a later date on top of the future version is valid").isEqualTo(3);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, holiday_treatment, accounting_mode, pay_consequence, source_clause) "
                + "VALUES (?, 'CASUAL', false, 1, DATE '2041-01-10', DATE '2041-01-01', 'ACTIVE', 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'to before from')", typeId)).hasMessageContaining("ck_lcr_dates");
    }

    // ---- B19: unsupported rule / category / status transitions -------------------------------------------------------------------------------------

    @Test void b19_unsupportedRulesCategoriesAndStatusTransitionsAreRejected() {
        violates(() -> governance.rule("cl-regular"), "MALFORMED_RULE_KEY");
        violates(() -> governance.rule("CL:REGULAR:X"), "MALFORMED_RULE_KEY");
        violates(() -> governance.rule("CL:MARTIAN"), "UNSUPPORTED_CATEGORY");
        violates(() -> governance.rule("NOSUCHLEAVE:REGULAR"), "UNSUPPORTED_RULE");
        violates(() -> governance.rule(code + ":CASUAL"), "RULE_NOT_FOUND");
        violates(() -> governance.propose(new ProposalRequest(code + ":MARTIAN", change("MAX_SPELL_DAYS", "3"), FUTURE, "r", "x"), maker.getId()), "UNSUPPORTED_CATEGORY");
        violates(() -> governance.proposals("WITHDRAWN", null), "UNSUPPORTED_STATUS");
        violates(() -> governance.approve("LPC-0000-000000", checker.getId(), null), "PROPOSAL_NOT_FOUND");
        assertThatThrownBy(() -> governance.propose(spell("3"), null)).isInstanceOf(AccessDeniedException.class);
        String ref = approved("3").proposalRef();
        violates(() -> governance.approve(ref, checker.getId(), null), "INVALID_STATUS_TRANSITION");              // approve twice
        assertThatThrownBy(() -> jdbc.update("UPDATE leave_policy_change_proposals SET status = 'PROPOSED' WHERE proposal_ref = ?", ref)).hasMessageContaining("LEAVE_POLICY_PROPOSAL_IMMUTABLE");
        assertThatThrownBy(() -> jdbc.update("UPDATE leave_policy_change_proposals SET status = 'WITHDRAWN' WHERE proposal_ref = ?", ref)).isNotNull();
        assertThat(rules()).isEqualTo(2);
    }

    @Test void aRetiredRuleCanNotBeChanged_andAStaleProposalCanNotBeApproved() {
        String ref = propose("3").proposalRef();
        jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, max_spell_days, holiday_treatment, accounting_mode, pay_consequence, source_clause) "
                + "VALUES (?, 'REGULAR', false, 2, DATE '2041-01-01', 'ACTIVE', 4, 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'out-of-band newer version')", typeId);
        violates(() -> governance.approve(ref, checker.getId(), null), "BASE_VERSION_STALE");
        governance.reject(ref, checker.getId(), "stale");
        jdbc.update("UPDATE leave_category_rules SET status = 'RETIRED' WHERE leave_type_id = ?", typeId);
        violates(() -> governance.propose(spell("2"), maker.getId()), "RULE_NOT_ACTIVE");
    }

    @Test void anApprovalAfterTheProposedEffectiveDateHasPassedIsRefused_andPreviewPersistsNothing() {
        String ref = propose("3").proposalRef();
        int proposals = count("SELECT count(*) FROM leave_policy_change_proposals"), audits = count("SELECT count(*) FROM leave_policy_change_audit");
        var preview = governance.preview(spell("2"));
        assertThat(preview.valid()).isFalse();                                                                     // open proposal conflict
        governance.reject(ref, checker.getId(), "reset");
        var ok = governance.preview(spell("2"));
        assertThat(ok.valid()).isTrue(); assertThat(ok.issues()).isEmpty(); assertThat(ok.prospective()).isTrue(); assertThat(ok.historicalRecalculation()).isFalse();
        assertThat(ok.currentVersion()).isEqualTo(1); assertThat(ok.proposedVersion()).isEqualTo(2); assertThat(ok.proposedEffectiveFrom()).isEqualTo(FUTURE); assertThat(ok.category()).isEqualTo("GOVERNED_CONFIGURATION");
        assertThat(ok.changes()).singleElement().satisfies(c -> { assertThat(c.currentValue()).isEqualByComparingTo("5"); assertThat(c.proposedValue()).isEqualByComparingTo("2"); });
        assertThat(count("SELECT count(*) FROM leave_policy_change_proposals")).as("preview persists nothing").isEqualTo(proposals);
        assertThat(count("SELECT count(*) FROM leave_policy_change_audit")).isEqualTo(audits + 1);                  // only the rejection above

        String again = propose("3").proposalRef();
        governance.setClock(Clock.fixed(FUTURE.plusDays(1).atStartOfDay(LeavePolicyService.IST).toInstant(), LeavePolicyService.IST));
        violates(() -> governance.approve(again, checker.getId(), null), "EFFECTIVE_DATE_NOT_FUTURE");
        assertThat(governance.proposal(again).status()).isEqualTo("PROPOSED");
        assertThat(rules()).isEqualTo(1);
    }

    // ---- B20: immutability of used / historical versions and of audit -----------------------------------------------------------------------------------

    @Test void b20_aHistoricalRuleVersionCanNotBeEditedDeletedReactivatedOrReclosed_andAuditIsAppendOnly() {
        String ref = approved("3").proposalRef();
        long r1 = ruleId(1), r2 = ruleId(2);
        for (String sql : List.of("UPDATE leave_category_rules SET max_spell_days = 99 WHERE id = " + r1, "UPDATE leave_category_rules SET max_spell_days = 99 WHERE id = " + r2,
                "UPDATE leave_category_rules SET accounting_mode = 'BALANCE' WHERE id = " + r1, "UPDATE leave_category_rules SET effective_from = DATE '2039-01-01' WHERE id = " + r2,
                "UPDATE leave_category_rules SET extra_params = '{\"x\":1}'::jsonb WHERE id = " + r1, "DELETE FROM leave_category_rules WHERE id = " + r1,
                "UPDATE leave_category_rules SET effective_to = DATE '2041-05-01' WHERE id = " + r1,                    // already closed: the period is history
                "UPDATE leave_category_evidence_requirements SET description = 'x' WHERE rule_id = " + r1, "DELETE FROM leave_category_evidence_requirements WHERE rule_id = " + r1,
                "UPDATE leave_policy_change_proposals SET reason = 'edited' WHERE proposal_ref = '" + ref + "'", "DELETE FROM leave_policy_change_proposals WHERE proposal_ref = '" + ref + "'",
                "UPDATE leave_policy_change_audit SET reason = 'edited' WHERE proposal_ref = '" + ref + "'", "DELETE FROM leave_policy_change_audit WHERE proposal_ref = '" + ref + "'")) {
            assertThatThrownBy(() -> jdbc.update(sql)).as(sql).hasMessageMatching("(?s).*(LEAVE_RULE_VERSION_IMMUTABLE|LEAVE_POLICY_PROPOSAL_IMMUTABLE|LEAVE_POLICY_AUDIT_IMMUTABLE).*");
        }
        jdbc.update("UPDATE leave_category_rules SET status = 'RETIRED' WHERE id = ?", r2);                          // the one permitted move
        assertThatThrownBy(() -> jdbc.update("UPDATE leave_category_rules SET status = 'ACTIVE' WHERE id = ?", r2)).hasMessageContaining("cannot be reactivated");
        assertThat(jdbc.queryForObject("SELECT max_spell_days FROM leave_category_rules WHERE id = ?", Integer.class, r1)).isEqualTo(5);
    }

    // ---- B21 / B22: audit ------------------------------------------------------------------------------------------------------------------------

    @Test void b21_b22_everyProposalApprovalAndRejectionIsAudited() {
        String approvedRef = approved("3").proposalRef();
        var audit = governance.audit(key, approvedRef);
        assertThat(audit).extracting(LeavePolicyGovernanceService.AuditView::action).containsExactly("PROPOSED", "APPROVED");
        var a = audit.get(1);
        assertThat(a.category()).isEqualTo("GOVERNED_CONFIGURATION"); assertThat(a.ruleKey()).isEqualTo(key); assertThat(a.statusAfter()).isEqualTo("APPROVED");
        assertThat(a.previousVersion()).isEqualTo(1); assertThat(a.newVersion()).isEqualTo(2); assertThat(a.effectiveFrom()).isEqualTo(FUTURE);
        assertThat(a.proposedBy()).isEqualTo(maker.getEmployeeCode()); assertThat(a.decidedBy()).isEqualTo(checker.getEmployeeCode()); assertThat(a.proposedAt()).isNotNull(); assertThat(a.actionAt()).isNotNull();
        assertThat(a.previousSnapshot().get("MAX_SPELL_DAYS")).isEqualByComparingTo("5"); assertThat(a.newSnapshot().get("MAX_SPELL_DAYS")).isEqualByComparingTo("3");
        assertThat(a.previousSnapshot().get("ANNUAL_LIMIT_DAYS")).isEqualByComparingTo("30"); assertThat(a.newSnapshot().get("ANNUAL_LIMIT_DAYS")).as("unchanged fields carried").isEqualByComparingTo("30");
        assertThat(a.changedFields()).containsExactly("MAX_SPELL_DAYS");
        assertThat(a.reason()).isEqualTo("Circular revises the spell limit"); assertThat(a.reference()).isEqualTo("JCI/HR/CIR/2041/07");
        assertThat(a.scope()).contains("REGULAR"); assertThat(a.correlationId()).isEqualTo(approvedRef);
        assertThat(audit.get(0).decidedBy()).as("the proposal event has no checker yet").isNull(); assertThat(audit.get(0).proposedBy()).isEqualTo(maker.getEmployeeCode());
    }

    @Test void b22_aRejectionIsAuditedWithItsReason() {
        String ref = propose("2").proposalRef();
        governance.reject(ref, checker.getId(), "Rejected: circular not yet issued");
        var audit = governance.audit(null, ref);
        assertThat(audit).extracting(LeavePolicyGovernanceService.AuditView::action).containsExactly("PROPOSED", "REJECTED");
        var r = audit.get(1);
        assertThat(r.statusAfter()).isEqualTo("REJECTED"); assertThat(r.reason()).isEqualTo("Rejected: circular not yet issued"); assertThat(r.decidedBy()).isEqualTo(checker.getEmployeeCode()); assertThat(r.proposedBy()).isEqualTo(maker.getEmployeeCode());
        assertThat(r.previousSnapshot().get("MAX_SPELL_DAYS")).isEqualByComparingTo("5"); assertThat(r.newSnapshot().get("MAX_SPELL_DAYS")).isEqualByComparingTo("2");
        assertThat(governance.proposals("REJECTED", key)).singleElement().satisfies(p -> assertThat(p.decisionRemarks()).isEqualTo("Rejected: circular not yet issued"));
    }

    // ---- B26: accepted V121 reference case is not touched by governance -------------------------------------------------------------------------------

    @Test void b26_theAcceptedV121ReferenceCaseIsUnchanged_DOJ_20_09_2026() {
        LocalDate doj = LocalDate.of(2026, 9, 20);
        assertThat(LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.CL_ANNUAL, doj, 2026)).isEqualByComparingTo("2");
        assertThat(LeaveCreditCalculator.leaveCardCredit(LeaveCreditCalculator.RH_ANNUAL, doj, 2026)).isEqualByComparingTo("1");
        assertThat(LeaveCreditCalculator.elCredit(doj, new LeaveCreditCalculator.HalfYear(2026, 2))).isEqualByComparingTo("7.5");
        assertThat(LeaveCreditCalculator.hplCredit(doj, new LeaveCreditCalculator.HalfYear(2026, 2))).isEqualByComparingTo("5");
    }
}
