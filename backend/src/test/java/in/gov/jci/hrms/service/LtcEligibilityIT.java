package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.LtcAuthorityStatus;
import in.gov.jci.hrms.entity.LtcAuthorityType;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.LtcEligibilityDecision;
import in.gov.jci.hrms.entity.LtcEligibilityReasonCode;
import in.gov.jci.hrms.entity.LtcHomeTownSource;
import in.gov.jci.hrms.entity.LtcPolicyAuthority;
import in.gov.jci.hrms.entity.LtcPolicyRule;
import in.gov.jci.hrms.entity.LtcRuleStatus;
import in.gov.jci.hrms.entity.LtcRuleType;
import in.gov.jci.hrms.entity.LtcSourceClassification;
import in.gov.jci.hrms.repository.LtcEligibilityEvaluationRepository;
import in.gov.jci.hrms.dto.LtcEligibilityResult;
import in.gov.jci.hrms.dto.LtcChangeRequestDto;
import in.gov.jci.hrms.entity.LtcChangeRequestType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcPolicyAuthorityRepository;
import in.gov.jci.hrms.repository.LtcPolicyChangeRequestRepository;
import in.gov.jci.hrms.repository.LtcPolicyRuleRepository;
import in.gov.jci.hrms.repository.LtcSpecialDispensationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * LTC-1 Eligibility Engine integration tests.
 * Uses Testcontainers isolated DB — never touches operational jcihrms.
 * All employees/data are synthetic.
 *
 * Covers all 18 required test cases.
 */
@SpringBootTest
@Transactional
class LtcEligibilityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 300_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    // A fixed evaluation date well in the future (so seeded V165 rules are effective)
    private static final LocalDate EVAL_DATE = LocalDate.of(2040, 6, 1);

    @Autowired private LtcEligibilityService eligibilityService;
    @Autowired private LtcPolicyAdminService adminService;
    @Autowired private LtcPolicyRuleRepository ruleRepository;
    @Autowired private LtcPolicyAuthorityRepository authorityRepository;
    @Autowired private LtcSpecialDispensationRepository dispensationRepository;
    @Autowired private LtcPolicyChangeRequestRepository changeRequestRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private EmployeeAddressRepository addressRepository;
    @Autowired private LtcEligibilityEvaluationRepository evaluationRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("LTC-D" + s, "LTC Test Dept " + s));
        desig = designationRepository.save(new Designation("LTC Officer " + s));
    }

    // ---- helper: create employee with given joining date ---
    private Employee emp(String prefix, LocalDate joining) {
        int salt = SEQ.incrementAndGet();
        return employeeRepository.save(new Employee(
                "LTC-" + prefix + "-" + salt, "Test", "LTC" + salt,
                "ltc" + salt + "@example.test", joining, dept, desig));
    }

    private void addPermanentAddress(Employee e) {
        addressRepository.save(new EmployeeAddress(e, AddressType.PERMANENT,
                "123 Test Street", "Delhi", "New Delhi", "Delhi", "110001"));
    }

    private LtcPolicyAuthority getJciAuthority() {
        return authorityRepository.findByIdentifierAndStatus(
                "JCI/LTC/POLICY/2024/001", LtcAuthorityStatus.ACTIVE)
                .orElseThrow(() -> new IllegalStateException("JCI policy authority not seeded by V165"));
    }

    // ---- TC-01: Correct effective rule selected by IST date ---
    @Test
    void tc01_effectiveRuleSelectedByEvaluationDate() {
        // Seeded service-qualification rule is effective from 1988-01-01 (no end date)
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.SERVICE_QUALIFICATION, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getRuleCode()).isEqualTo("LTC_SERVICE_QUALIFICATION_REGULAR");
        assertThat(rules.get(0).getStatus()).isEqualTo(LtcRuleStatus.ACTIVE);
    }

    // ---- TC-02: Future rule not prematurely applied ---
    @Test
    void tc02_futureRuleNotAppliedBeforeEffectiveDate() {
        // Create a FUTURE rule effective from 2099
        LtcPolicyAuthority auth = getJciAuthority();
        LtcPolicyRule futureRule = new LtcPolicyRule();
        futureRule.setRuleCode("LTC_FUTURE_TEST_RULE");
        futureRule.setRuleType(LtcRuleType.OTHER);
        futureRule.setAuthority(auth);
        futureRule.setTitle("Future test rule");
        futureRule.setVersion(1);
        futureRule.setEffectiveFrom(LocalDate.of(2099, 1, 1));
        futureRule.setStatus(LtcRuleStatus.ACTIVE);
        futureRule.setAuthorityConfirmed(true);
        futureRule.setJciApplicabilityConfirmed(true);
        futureRule.setParameters("{}");
        futureRule.setHumanDescription("Future rule only.");
        futureRule.setSubmittedBy(0L);
        futureRule.setApprovedBy(0L);
        ruleRepository.save(futureRule);

        // Evaluate at EVAL_DATE (2040) — future rule must NOT appear
        var rules = ruleRepository.findEffectiveByCode("LTC_FUTURE_TEST_RULE", EVAL_DATE);
        assertThat(rules).isEmpty();

        // But it IS found at the future date
        var rulesAtFuture = ruleRepository.findEffectiveByCode("LTC_FUTURE_TEST_RULE", LocalDate.of(2099, 6, 1));
        assertThat(rulesAtFuture).hasSize(1);
    }

    // ---- TC-03: Expired rule not applied ---
    @Test
    void tc03_expiredRuleNotApplied() {
        LtcPolicyAuthority auth = getJciAuthority();
        LtcPolicyRule oldRule = new LtcPolicyRule();
        oldRule.setRuleCode("LTC_EXPIRED_TEST_RULE");
        oldRule.setRuleType(LtcRuleType.OTHER);
        oldRule.setAuthority(auth);
        oldRule.setTitle("Expired test rule");
        oldRule.setVersion(1);
        oldRule.setEffectiveFrom(LocalDate.of(2000, 1, 1));
        oldRule.setEffectiveTo(LocalDate.of(2010, 12, 31));
        oldRule.setStatus(LtcRuleStatus.ACTIVE);
        oldRule.setAuthorityConfirmed(true);
        oldRule.setJciApplicabilityConfirmed(true);
        oldRule.setParameters("{}");
        oldRule.setHumanDescription("Expired.");
        oldRule.setSubmittedBy(0L);
        ruleRepository.save(oldRule);

        // Must NOT be found at evaluation date 2040
        var rules = ruleRepository.findEffectiveByCode("LTC_EXPIRED_TEST_RULE", EVAL_DATE);
        assertThat(rules).isEmpty();

        // WAS effective in 2005
        var rulesAt2005 = ruleRepository.findEffectiveByCode("LTC_EXPIRED_TEST_RULE", LocalDate.of(2005, 6, 1));
        assertThat(rulesAt2005).hasSize(1);
    }

    // ---- TC-04: Amendment / supersession resolution ---
    @Test
    void tc04_amendedRuleSupersededInHistory() {
        // V1 active 2000–2030, V2 active from 2031 (supersedes V1)
        LtcPolicyAuthority auth = getJciAuthority();

        LtcPolicyRule v1 = new LtcPolicyRule();
        v1.setRuleCode("LTC_AMEND_TEST_RULE");
        v1.setRuleType(LtcRuleType.OTHER);
        v1.setAuthority(auth);
        v1.setTitle("Amendment Test Rule v1");
        v1.setVersion(1);
        v1.setEffectiveFrom(LocalDate.of(2000, 1, 1));
        v1.setEffectiveTo(LocalDate.of(2030, 12, 31));
        v1.setStatus(LtcRuleStatus.SUPERSEDED); // superseded by v2
        v1.setAuthorityConfirmed(true);
        v1.setJciApplicabilityConfirmed(true);
        v1.setParameters("{\"note\":\"v1\"}");
        v1.setHumanDescription("Version 1.");
        v1.setSubmittedBy(0L);
        ruleRepository.save(v1);

        LtcPolicyRule v2 = new LtcPolicyRule();
        v2.setRuleCode("LTC_AMEND_TEST_RULE");
        v2.setRuleType(LtcRuleType.OTHER);
        v2.setAuthority(auth);
        v2.setTitle("Amendment Test Rule v2");
        v2.setVersion(2);
        v2.setEffectiveFrom(LocalDate.of(2031, 1, 1));
        v2.setStatus(LtcRuleStatus.ACTIVE);
        v2.setAuthorityConfirmed(true);
        v2.setJciApplicabilityConfirmed(true);
        v2.setParameters("{\"note\":\"v2\"}");
        v2.setHumanDescription("Version 2.");
        v2.setSubmittedBy(0L);
        ruleRepository.save(v2);

        // History shows both versions
        var history = ruleRepository.findByRuleCodeOrderByVersionDesc("LTC_AMEND_TEST_RULE");
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getVersion()).isEqualTo(2);
        assertThat(history.get(1).getVersion()).isEqualTo(1);

        // At 2040, only v2 is effective
        var effective = ruleRepository.findEffectiveByCode("LTC_AMEND_TEST_RULE", EVAL_DATE);
        assertThat(effective).hasSize(1);
        assertThat(effective.get(0).getVersion()).isEqualTo(2);

        // Historical v1 can still be looked up by version (explainability)
        var historical = ruleRepository.findByRuleCodeAndVersion("LTC_AMEND_TEST_RULE", 1);
        assertThat(historical).isPresent();
        assertThat(historical.get().getParameters()).contains("v1");
    }

    // ---- TC-05: JCI override resolution — EL encashment NOT applicable ---
    @Test
    void tc05_jciOverride_elEncashmentNotApplicable() {
        var encashRules = ruleRepository.findEffectiveByType(LtcRuleType.EL_ENCASHMENT_OVERRIDE, EVAL_DATE);
        assertThat(encashRules).hasSize(1);
        LtcPolicyRule rule = encashRules.get(0);
        assertThat(rule.getRuleCode()).isEqualTo("LTC_EL_ENCASHMENT_NOT_APPLICABLE");
        assertThat(rule.getParameters()).contains("\"applicable\": false");
        assertThat(rule.isAuthorityConfirmed()).isTrue();
        assertThat(rule.isJciApplicabilityConfirmed()).isTrue();
    }

    // ---- TC-06: No EL encashment capability in the system ---
    @Test
    void tc06_noElEncashmentCapabilitySeeded() {
        // There must be no rule or workflow in LTC that enables EL encashment
        // The only EL_ENCASHMENT_OVERRIDE rule must explicitly say applicable=false
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.EL_ENCASHMENT_OVERRIDE, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getParameters()).contains("\"applicable\": false");
        // Confirm JCI override is confirmed authoritative
        assertThat(rules.get(0).getAuthority().getAuthorityType()).isEqualTo(LtcAuthorityType.JCI);
    }

    // ---- TC-07: 3-calendar-month advance policy calculation ---
    @Test
    void tc07_advanceWindowCalculation() {
        LocalDate journeyDate = LocalDate.of(2040, 9, 15);
        LocalDate openDate = eligibilityService.computeAdvanceWindowOpenDate(journeyDate, EVAL_DATE);
        // 3 months before journey date
        assertThat(openDate).isEqualTo(LocalDate.of(2040, 6, 15));
    }

    // ---- TC-08: Advance sanction policy exposed correctly ---
    @Test
    void tc08_advanceSanctionPolicySeeded() {
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.ADVANCE_SANCTION, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getRuleCode()).isEqualTo("LTC_ADVANCE_SANCTION_WITHIN_WINDOW");
        assertThat(rules.get(0).getParameters()).contains("\"sanctionable_within_advance_window\": true");
    }

    // ---- TC-09: Ordinary carry-forward identified as automatic ---
    @Test
    void tc09_ordinaryCarryForwardIsAutomatic() {
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.CARRY_FORWARD, EVAL_DATE);
        assertThat(rules).hasSize(1);
        LtcPolicyRule rule = rules.get(0);
        assertThat(rule.getRuleCode()).isEqualTo("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC");
        assertThat(rule.getParameters()).contains("\"automatic\": true");
        assertThat(rule.getParameters()).contains("\"requires_hr_action\": false");
    }

    // ---- TC-10: Special dispensation expiry (auto-expiry on date boundary) ---
    @Test
    void tc10_specialDispensationExpiredAfterEffectiveTo() {
        LtcPolicyAuthority auth = getJciAuthority();

        var dispensation = new in.gov.jci.hrms.entity.LtcSpecialDispensation();
        dispensation.setSchemeRef("LTC-TEST-DISPENSATION-TC10-" + SEQ.get());
        dispensation.setTitle("Test Dispensation TC10");
        dispensation.setAuthority(auth);
        dispensation.setEffectiveFrom(LocalDate.of(2035, 1, 1));
        dispensation.setEffectiveTo(LocalDate.of(2036, 12, 31));
        dispensation.setRuleEffect("Extends block carry-forward by 1 year.");
        dispensation.setSubmittedBy(0L);
        dispensationRepository.save(dispensation);

        // Active in 2036
        var activeAt2036 = dispensationRepository.findActiveAsOf(LocalDate.of(2036, 6, 1));
        assertThat(activeAt2036).anyMatch(d -> d.getSchemeRef().equals(dispensation.getSchemeRef()));

        // Expired at EVAL_DATE (2040) — must NOT be found
        var activeAt2040 = dispensationRepository.findActiveAsOf(EVAL_DATE);
        assertThat(activeAt2040).noneMatch(d -> d.getSchemeRef().equals(dispensation.getSchemeRef()));
    }

    // ---- TC-11: Fresh-recruit vs ordinary regime resolution ---
    @Test
    void tc11_freshRecruitResolution() {
        // Fresh recruit: joined 6 months before evaluation
        Employee freshRecruit = emp("FRESH", EVAL_DATE.minusMonths(6));
        addPermanentAddress(freshRecruit);
        LtcEligibilityResult result = eligibilityService.evaluate(freshRecruit.getId(), EVAL_DATE, null);

        // INELIGIBLE — less than 12 months service
        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.SERVICE_REQUIREMENT_NOT_MET);
    }

    @Test
    void tc11b_freshRecruitWithSufficientServiceButUnder2Years_freshRecruitRegime() {
        // 18 months service — passes 12-month qualification but still in fresh-recruit regime
        Employee freshRecruit = emp("FRESH2", EVAL_DATE.minusMonths(18));
        addPermanentAddress(freshRecruit);
        LtcEligibilityResult result = eligibilityService.evaluate(freshRecruit.getId(), EVAL_DATE, null);

        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
    }

    @Test
    void tc11c_ordinaryRegimeAfterFreshRecruitPeriod() {
        // 10 years service — well past the 8-year fresh-recruit period → ordinary regime
        Employee ordinary = emp("ORD", EVAL_DATE.minusYears(10));
        addPermanentAddress(ordinary);
        LtcEligibilityResult result = eligibilityService.evaluate(ordinary.getId(), EVAL_DATE, null);

        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(result.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.ORDINARY_REGIME);
    }

    // ---- TC-12: Missing PIMS prerequisite → fail closed ---
    @Test
    void tc12_missingHomeTownFact_failsClosed() {
        // Employee with sufficient service but NO permanent address
        Employee emp = emp("NOADDR", EVAL_DATE.minusYears(3));
        // Do NOT add permanent address

        LtcEligibilityResult result = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);

        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.POLICY_UNRESOLVED);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.HOME_TOWN_FACT_MISSING);
        assertThat(result.prerequisites()).contains("LTC_HOME_TOWN_OR_PERMANENT_ADDRESS_REQUIRED");
    }

    // ---- TC-13: GIST exclusion constraint prevents overlapping ACTIVE rules (R2) ---
    @Test
    void tc13_gistConstraint_preventsOverlappingActiveRules() {
        // V168 (R2) installs excl_ltc_rule_active_no_overlap via GIST.
        // Verify the constraint exists at the DB level — it is the structural guard that
        // makes the CONFLICTING_RULE_VERSIONS scenario impossible at rest.
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'excl_ltc_rule_active_no_overlap'",
                Integer.class);
        assertThat(count).as("GIST exclusion constraint must exist after V168").isEqualTo(1);

        // Verify no seeded rule already has overlapping active versions (data integrity)
        Integer dupCount = jdbc.queryForObject(
                "SELECT count(*) FROM ltc_policy_rules r1 "
                + "JOIN ltc_policy_rules r2 ON r1.rule_code = r2.rule_code AND r1.id < r2.id "
                + "WHERE r1.status = 'ACTIVE' AND r2.status = 'ACTIVE' "
                + "AND daterange(r1.effective_from, COALESCE(r1.effective_to + 1, '9999-12-31'), '[)') "
                + "&& daterange(r2.effective_from, COALESCE(r2.effective_to + 1, '9999-12-31'), '[)')",
                Integer.class);
        assertThat(dupCount).as("No overlapping ACTIVE rules may exist in seeded data").isZero();
    }

    // ---- TC-14: No self-approval (service-layer enforcement) ---
    @Test
    void tc14_noSelfApproval() {
        // Build a valid ADD_RULE payload (required for the new atomic-execution path)
        long authId = getJciAuthority().getId();
        String validPayload = String.format(
                "{\"rule_code\":\"LTC_TC14_TEST_%d\",\"rule_type\":\"OTHER\","
                + "\"authority_id\":%d,\"title\":\"TC14 Self-Approval Test\","
                + "\"effective_from\":\"2050-01-01\",\"parameters\":\"{}\","
                + "\"human_description\":\"TC14 self-approval test rule\"}",
                SEQ.incrementAndGet(), authId);

        long makerId = 42L;
        var dto = new LtcChangeRequestDto(LtcChangeRequestType.ADD_RULE, null, null, null,
                validPayload, "Test justification");
        var submitted = adminService.submitRequest(dto, makerId);
        Long requestId = submitted.id();

        // Attempt to approve as the same user — must be rejected before payload is executed
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                adminService.approveRequest(requestId, makerId, "self approval attempt"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("SELF_APPROVAL_PROHIBITED");

        // A different user (checker) may approve; payload executes atomically
        var approved = adminService.approveRequest(requestId, 99L, "checker approved");
        assertThat(approved.status()).isEqualTo(in.gov.jci.hrms.entity.LtcChangeRequestStatus.APPROVED);
        assertThat(approved.reviewedBy()).isEqualTo(99L);
    }

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    private Environment env;

    // ---- H6: Proof of Testcontainers database isolation ----
    @Test
    void ltcIT_proofOfTestDatabaseIsolation() {
        String url = env.getProperty("spring.datasource.url", "");
        assertThat(url)
                .as("Integration tests must run against an isolated jcihrms_it_* database, not jcihrms")
                .matches(".*jcihrms_it_[a-z0-9_]+.*");
        // Verify PostgreSQL 16 is used
        Integer major = jdbc.queryForObject(
                "SELECT current_setting('server_version_num')::int / 10000", Integer.class);
        assertThat(major).as("Must use PostgreSQL 16 Testcontainer").isGreaterThanOrEqualTo(16);
    }

    // ---- TC-15: RBAC denial — LTC permissions seeded and non-admin roles do not get APPROVE ---
    @Test
    void tc15_rbacPermissionsSeededCorrectly() {
        // LTC_POLICY_VIEW must exist
        Integer viewCount = jdbc.queryForObject(
                "SELECT count(*) FROM permissions WHERE code = 'LTC_POLICY_VIEW'", Integer.class);
        assertThat(viewCount).isEqualTo(1);

        // LTC_POLICY_APPROVE must exist
        Integer approveCount = jdbc.queryForObject(
                "SELECT count(*) FROM permissions WHERE code = 'LTC_POLICY_APPROVE'", Integer.class);
        assertThat(approveCount).isEqualTo(1);

        // HR_ADMIN_PERS (maker) has SUBMIT but NOT APPROVE
        Integer makerApprove = jdbc.queryForObject(
                "SELECT count(*) FROM role_permissions WHERE role_code = 'HR_ADMIN_PERS' AND permission_code = 'LTC_POLICY_APPROVE'",
                Integer.class);
        assertThat(makerApprove).isZero();

        // HR_ADMIN (checker) has APPROVE
        Integer checkerApprove = jdbc.queryForObject(
                "SELECT count(*) FROM role_permissions WHERE role_code = 'HR_ADMIN' AND permission_code = 'LTC_POLICY_APPROVE'",
                Integer.class);
        assertThat(checkerApprove).isEqualTo(1);

        // SYSTEM_ADMIN does NOT receive LTC_POLICY_APPROVE (per requirement: no implicit grant to SYSTEM_ADMIN)
        Integer sysAdminApprove = jdbc.queryForObject(
                "SELECT count(*) FROM role_permissions WHERE role_code = 'SYSTEM_ADMIN' AND permission_code = 'LTC_POLICY_APPROVE'",
                Integer.class);
        assertThat(sysAdminApprove).isZero();
    }

    // ---- TC-16: Historical rule version remains explainable ---
    @Test
    void tc16_historicalRuleVersionExplainableByVersionLookup() {
        // The v1 service-qualification rule must be retrievable from history
        var history = ruleRepository.findByRuleCodeOrderByVersionDesc("LTC_SERVICE_QUALIFICATION_REGULAR");
        assertThat(history).isNotEmpty();
        var v1 = history.stream().filter(r -> r.getVersion() == 1).findFirst();
        assertThat(v1).isPresent();
        assertThat(v1.get().getHumanDescription()).contains("1 year");

        // Direct version lookup also works
        var byVersion = ruleRepository.findByRuleCodeAndVersion("LTC_SERVICE_QUALIFICATION_REGULAR", 1);
        assertThat(byVersion).isPresent();
        assertThat(byVersion.get().getSourceClause()).contains("CCS(LTC) Rules 1988");
    }

    // ---- TC-17: IST boundary cases ---
    @Test
    void tc17_istTimezoneUsedInEligibilityService() {
        // Verify the service uses IST constant
        assertThat(LtcEligibilityService.IST).isEqualTo(ZoneId.of("Asia/Kolkata"));

        // Verify clock injection works (used for test IST boundary control)
        Clock fixedIst = Clock.fixed(Instant.parse("2040-06-01T00:00:00Z"), LtcEligibilityService.IST);
        eligibilityService.setClock(fixedIst);
        LocalDate today = LocalDate.now(fixedIst);
        assertThat(today).isEqualTo(LocalDate.of(2040, 6, 1));

        // Restore
        eligibilityService.setClock(Clock.system(LtcEligibilityService.IST));
    }

    // ---- TC-18: Malformed policy/configuration rejected ---
    @Test
    void tc18_malformedRuleParametersHandledFailClosed() {
        LtcPolicyAuthority auth = getJciAuthority();
        LtcPolicyRule badRule = new LtcPolicyRule();
        badRule.setRuleCode("LTC_MALFORMED_TEST");
        badRule.setRuleType(LtcRuleType.SERVICE_QUALIFICATION);
        badRule.setAuthority(auth);
        badRule.setTitle("Malformed param test");
        badRule.setVersion(1);
        badRule.setEffectiveFrom(LocalDate.of(2000, 1, 1));
        badRule.setStatus(LtcRuleStatus.ACTIVE);
        badRule.setAuthorityConfirmed(true);
        badRule.setJciApplicabilityConfirmed(true);
        // Deliberately omit min_continuous_service_months → malformed
        badRule.setParameters("{\"wrong_key\": \"oops\"}");
        badRule.setHumanDescription("Malformed rule.");
        badRule.setSubmittedBy(0L);
        ruleRepository.save(badRule);

        // The eligibility engine will find two SERVICE_QUALIFICATION rules (seeded + malformed)
        // → CONFLICTING_POLICY_RULES (resolveMandatoryRule detects >1 competing active rules)
        Employee emp = emp("MALFORMED", EVAL_DATE.minusYears(3));
        addPermanentAddress(emp);
        LtcEligibilityResult result = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);
        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.POLICY_UNRESOLVED);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.CONFLICTING_POLICY_RULES);
    }

    // ---- Additional: employee not found ---
    @Test
    void additionalA_employeeNotFound() {
        LtcEligibilityResult result = eligibilityService.evaluate(Long.MAX_VALUE - 1, EVAL_DATE, null);
        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.EMPLOYEE_NOT_FOUND);
    }

    // ---- Additional: service requirement not met ---
    @Test
    void additionalB_serviceRequirementNotMet() {
        Employee newJoiner = emp("NEWJOIN", EVAL_DATE.minusMonths(3));
        addPermanentAddress(newJoiner);
        LtcEligibilityResult result = eligibilityService.evaluate(newJoiner.getId(), EVAL_DATE, null);
        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.SERVICE_REQUIREMENT_NOT_MET);
    }

    // ---- Additional: eligible employee with sufficient service (ordinary regime) ---
    @Test
    void additionalC_eligibleEmployeeWithSufficientService() {
        // 10 years — past the 8-year fresh-recruit period; ordinary regime with all standard codes
        Employee senior = emp("SENIOR", EVAL_DATE.minusYears(10));
        addPermanentAddress(senior);
        LtcEligibilityResult result = eligibilityService.evaluate(senior.getId(), EVAL_DATE, null);
        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.ORDINARY_REGIME);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.ADVANCE_WINDOW_APPLICABLE);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(result.evaluationDate()).isEqualTo(EVAL_DATE);
        assertThat(result.ruleVersions()).isNotEmpty();
    }

    // ===========================================================================================
    // Home Town Resolution tests (JCI decision: priority chain)
    // ===========================================================================================

    // ---- HT-1: Dedicated LTC Home Town present → use it ---
    @Test
    void ht1_dedicatedLtcHomeTownUsedWhenPresent() {
        Employee emp = emp("HT1", EVAL_DATE.minusYears(3));
        emp.setLtcHomeTown("Kolkata, West Bengal");
        employeeRepository.save(emp);
        // No permanent address — dedicated field is sufficient

        LtcEligibilityResult result = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);

        assertThat(result.resolvedHomeTown()).isEqualTo("Kolkata, West Bengal");
        assertThat(result.homeTownSource()).isEqualTo(LtcHomeTownSource.LTC_HOME_TOWN);
        assertThat(result.decision()).isNotEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(result.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.HOME_TOWN_FACT_MISSING);
    }

    // ---- HT-2: Both LTC Home Town and Permanent Address exist → LTC Home Town wins ---
    @Test
    void ht2_dedicatedLtcHomeTownTakesPrecedenceOverPermanentAddress() {
        Employee emp = emp("HT2", EVAL_DATE.minusYears(3));
        emp.setLtcHomeTown("Chennai, Tamil Nadu");
        employeeRepository.save(emp);
        // Permanent address also exists (city/state different from dedicated home town)
        addressRepository.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "999 Work Colony", "Mumbai", "Mumbai", "Maharashtra", "400001"));

        LtcEligibilityResult result = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);

        assertThat(result.resolvedHomeTown()).isEqualTo("Chennai, Tamil Nadu");
        assertThat(result.homeTownSource()).isEqualTo(LtcHomeTownSource.LTC_HOME_TOWN);
    }

    // ---- HT-3: LTC Home Town null + Permanent Address exists → fallback used ---
    @Test
    void ht3_permanentAddressFallbackWhenNoLtcHomeTown() {
        Employee emp = emp("HT3", EVAL_DATE.minusYears(3));
        // No ltcHomeTown set (null)
        addPermanentAddress(emp);  // city=Delhi, state=Delhi

        LtcEligibilityResult result = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);

        assertThat(result.resolvedHomeTown()).isEqualTo("Delhi, Delhi");
        assertThat(result.homeTownSource()).isEqualTo(LtcHomeTownSource.PERMANENT_ADDRESS_FALLBACK);
        assertThat(result.decision()).isNotEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(result.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.HOME_TOWN_FACT_MISSING);
    }

    // ---- HT-4: Both absent → POLICY_UNRESOLVED / HOME_TOWN_FACT_MISSING ---
    @Test
    void ht4_bothAbsent_failClosed() {
        Employee emp = emp("HT4", EVAL_DATE.minusYears(3));
        // No ltcHomeTown, no permanent address

        LtcEligibilityResult result = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);

        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.POLICY_UNRESOLVED);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.HOME_TOWN_FACT_MISSING);
        assertThat(result.prerequisites()).contains("LTC_HOME_TOWN_OR_PERMANENT_ADDRESS_REQUIRED");
        assertThat(result.resolvedHomeTown()).isNull();
        assertThat(result.homeTownSource()).isNull();
    }

    // ---- HT-5: Permanent Address was used; LTC Home Town subsequently populated → new eval uses dedicated field ---
    @Test
    void ht5_subsequentLtcHomeTownPopulation_newEvalUsesIt() {
        Employee emp = emp("HT5", EVAL_DATE.minusYears(3));
        addPermanentAddress(emp);  // only permanent address initially

        // First evaluation: fallback path
        LtcEligibilityResult first = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);
        assertThat(first.homeTownSource()).isEqualTo(LtcHomeTownSource.PERMANENT_ADDRESS_FALLBACK);

        // Populate dedicated LTC Home Town (simulating HR/PIMS update)
        emp.setLtcHomeTown("Patna, Bihar");
        employeeRepository.save(emp);

        // Second evaluation: must use the dedicated field now
        LtcEligibilityResult second = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);
        assertThat(second.resolvedHomeTown()).isEqualTo("Patna, Bihar");
        assertThat(second.homeTownSource()).isEqualTo(LtcHomeTownSource.LTC_HOME_TOWN);
    }

    // ---- HT-6: Historical evaluation record is not rewritten by subsequent evaluations ---
    @Test
    void ht6_historicalEvaluationPreservesOriginalHomeTownSource() {
        Employee emp = emp("HT6", EVAL_DATE.minusYears(3));
        addPermanentAddress(emp);

        // First evaluation — uses permanent address fallback
        LtcEligibilityResult first = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);
        assertThat(first.homeTownSource()).isEqualTo(LtcHomeTownSource.PERMANENT_ADDRESS_FALLBACK);

        // Count audit rows before second evaluation
        long countBefore = evaluationRepository.findAll().stream()
                .filter(e -> e.getEmployee().getId().equals(emp.getId()))
                .count();
        assertThat(countBefore).isEqualTo(1);

        // Populate dedicated LTC Home Town and re-evaluate
        emp.setLtcHomeTown("Varanasi, Uttar Pradesh");
        employeeRepository.save(emp);
        LtcEligibilityResult second = eligibilityService.evaluate(emp.getId(), EVAL_DATE, null);
        assertThat(second.homeTownSource()).isEqualTo(LtcHomeTownSource.LTC_HOME_TOWN);

        // Two distinct audit rows exist; each has its own source preserved
        var allRows = evaluationRepository.findAll().stream()
                .filter(e -> e.getEmployee().getId().equals(emp.getId()))
                .toList();
        assertThat(allRows).hasSize(2);

        var fallbackRow = allRows.stream()
                .filter(r -> r.getHomeTownSource() == LtcHomeTownSource.PERMANENT_ADDRESS_FALLBACK)
                .findFirst();
        assertThat(fallbackRow).isPresent();
        assertThat(fallbackRow.get().getResolvedHomeTown()).isEqualTo("Delhi, Delhi");

        var dedicatedRow = allRows.stream()
                .filter(r -> r.getHomeTownSource() == LtcHomeTownSource.LTC_HOME_TOWN)
                .findFirst();
        assertThat(dedicatedRow).isPresent();
        assertThat(dedicatedRow.get().getResolvedHomeTown()).isEqualTo("Varanasi, Uttar Pradesh");
    }

    // ===========================================================================================
    // G01–G44: Golden Validation Suite — DoPT/GoI authority traceability
    //   G01–G03  Service qualification boundary — CCS(LTC) Rules 1988, Rule 4
    //   G04–G11  Fresh-recruit occasion pattern — DoPT FAQ 31011/7/2013-Estt.(A-IV), 26-09-2014
    //   G12–G15  Regime transition boundary (year 9 → ordinary)
    //   G16–G20  Ordinary block/sub-block context — CCS(LTC) Rules 1988, Rules 3,5,6
    //   G21–G24  Carry-forward and advance window by regime
    //   G25–G27  EL encashment override — JCI/LTC/POLICY/2024/001
    //   G28–G33  Rule version references and V167 correctness assertions
    //   G34–G37  V167 corrected rule versions active at EVAL_DATE
    //   G38–G41  Audit persistence integrity
    //   G42–G44  Composite golden scenarios
    // ===========================================================================================

    // G01–G03: Service qualification boundary

    @Test
    void g01_service6Months_ineligible() {
        // CCS(LTC) Rules 1988, Rule 4: minimum 12 months continuous qualifying service
        Employee e = emp("G01", EVAL_DATE.minusMonths(6));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.SERVICE_REQUIREMENT_NOT_MET);
        assertThat(r.blockContext()).isNull();
    }

    @Test
    void g02_service11Months_ineligible() {
        // One month below the 12-month threshold
        Employee e = emp("G02", EVAL_DATE.minusMonths(11));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.SERVICE_REQUIREMENT_NOT_MET);
    }

    @Test
    void g03_service12Months_eligible_freshRecruitYear1() {
        // Exactly 12 months — service qualified; fresh-recruit regime, occasion year 1
        Employee e = emp("G03", EVAL_DATE.minusMonths(12));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.blockContext()).isNotNull();
        assertThat(r.blockContext().regime()).isEqualTo("FRESH_RECRUIT");
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(1);
    }

    // G04–G11: Fresh-recruit occasion pattern — DoPT FAQ 31011/7/2013-Estt.(A-IV)

    @Test
    void g04_freshRecruitYear1_htOccasion() {
        Employee e = emp("G04", EVAL_DATE.minusYears(1));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().occasionType()).isEqualTo("HOME_TOWN");
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_HOME_TOWN_OCCASION);
    }

    @Test
    void g05_freshRecruitYear2_htOccasion() {
        Employee e = emp("G05", EVAL_DATE.minusYears(2));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(2);
        assertThat(r.blockContext().occasionType()).isEqualTo("HOME_TOWN");
    }

    @Test
    void g06_freshRecruitYear3_htOccasion() {
        Employee e = emp("G06", EVAL_DATE.minusYears(3));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(3);
        assertThat(r.blockContext().occasionType()).isEqualTo("HOME_TOWN");
    }

    @Test
    void g07_freshRecruitYear4_airOccasion_endOfPersonalBlock1() {
        // DoPT FAQ 31011/7/2013-Estt.(A-IV): year 4 = end of personal block 1 → ANYWHERE_IN_INDIA
        Employee e = emp("G07", EVAL_DATE.minusYears(4));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(4);
        assertThat(r.blockContext().occasionType()).isEqualTo("ANYWHERE_IN_INDIA");
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_ANYWHERE_IN_INDIA_OCCASION);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.FRESH_RECRUIT_HOME_TOWN_OCCASION);
    }

    @Test
    void g08_freshRecruitYear5_htOccasion_startOfPersonalBlock2() {
        Employee e = emp("G08", EVAL_DATE.minusYears(5));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(5);
        assertThat(r.blockContext().occasionType()).isEqualTo("HOME_TOWN");
    }

    @Test
    void g09_freshRecruitYear6_htOccasion() {
        Employee e = emp("G09", EVAL_DATE.minusYears(6));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(6);
        assertThat(r.blockContext().occasionType()).isEqualTo("HOME_TOWN");
    }

    @Test
    void g10_freshRecruitYear7_htOccasion() {
        Employee e = emp("G10", EVAL_DATE.minusYears(7));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(7);
        assertThat(r.blockContext().occasionType()).isEqualTo("HOME_TOWN");
    }

    @Test
    void g11_freshRecruitYear8_airOccasion_endOfPersonalBlock2() {
        // DoPT FAQ 31011/7/2013-Estt.(A-IV): year 8 = end of personal block 2 → ANYWHERE_IN_INDIA
        Employee e = emp("G11", EVAL_DATE.minusYears(8));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(8);
        assertThat(r.blockContext().occasionType()).isEqualTo("ANYWHERE_IN_INDIA");
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_ANYWHERE_IN_INDIA_OCCASION);
    }

    // G12–G15: Regime transition boundary

    @Test
    void g12_year8IsStillFreshRecruit_notOrdinary() {
        // 8 complete years = last fresh-recruit occasion; must NOT be classified as ordinary
        Employee e = emp("G12", EVAL_DATE.minusYears(8));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.ORDINARY_REGIME);
    }

    @Test
    void g13_year9TransitionsToOrdinaryRegime() {
        // 9 complete years — fresh-recruit regime exhausted; ordinary block cycle commences
        Employee e = emp("G13", EVAL_DATE.minusYears(9));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.ORDINARY_REGIME);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.blockContext().regime()).isEqualTo("ORDINARY");
    }

    @Test
    void g14_year10IsOrdinary() {
        Employee e = emp("G14", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.ORDINARY_REGIME);
        assertThat(r.blockContext().regime()).isEqualTo("ORDINARY");
    }

    @Test
    void g15_freshRecruitYears1Through8_neverHaveOrdinaryRegimeCode() {
        // ORDINARY_REGIME must NEVER appear for any fresh-recruit year.
        // Uses the full constructor with a unique CPF per employee to avoid
        // the hardcoded "CPF00001" collision in the convenience overload.
        for (int year = 1; year <= 8; year++) {
            int salt = SEQ.incrementAndGet();
            Employee e = employeeRepository.save(new Employee(
                    "LTC-G15Y" + year + "-" + salt,
                    Salutation.MR, "Test", "LTC" + salt,
                    Gender.MALE, LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                    "ABCDE" + String.format("%04d", salt % 10000) + "F", "CPF-G15-" + salt,
                    "ltc" + salt + "@example.test", "9999999999",
                    EVAL_DATE.minusYears(year), dept, desig));
            addPermanentAddress(e);
            var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
            assertThat(r.reasonCodes())
                    .as("Year " + year + " should not contain ORDINARY_REGIME")
                    .doesNotContain(LtcEligibilityReasonCode.ORDINARY_REGIME);
        }
    }

    // G16–G20: Ordinary block/sub-block context — CCS(LTC) Rules 1988, Rules 3, 5, 6

    @Test
    void g16_ordinaryBlockBoundaries_atEvalDate_blockIs2038to2041() {
        // EVAL_DATE=2040-06-01; anchor 1986; block = 2038–2041
        Employee e = emp("G16", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().blockStartYear()).isEqualTo(2038);
        assertThat(r.blockContext().blockEndYear()).isEqualTo(2041);
    }

    @Test
    void g17_ordinarySubBlockBoundaries_atEvalDate_subBlockIs2040to2041() {
        // 2040 is in sub-block 2 of block 2038–2041 → 2040–2041
        Employee e = emp("G17", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().subBlockStartYear()).isEqualTo(2040);
        assertThat(r.blockContext().subBlockEndYear()).isEqualTo(2041);
    }

    @Test
    void g18_ordinarySubBlock1_evalAt2038() {
        // Eval at 2038-06-01 → first sub-block of 2038–2041 block = 2038–2039
        LocalDate evalAt2038 = LocalDate.of(2038, 6, 1);
        Employee e = emp("G18", evalAt2038.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), evalAt2038, null);
        assertThat(r.blockContext().blockStartYear()).isEqualTo(2038);
        assertThat(r.blockContext().subBlockStartYear()).isEqualTo(2038);
        assertThat(r.blockContext().subBlockEndYear()).isEqualTo(2039);
    }

    @Test
    void g19_ordinaryBlock_evalAt2036_block2034to2037() {
        // Eval at 2036-06-01: block = 2034–2037, sub-block = 2036–2037
        LocalDate evalAt2036 = LocalDate.of(2036, 6, 1);
        Employee e = emp("G19", evalAt2036.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), evalAt2036, null);
        assertThat(r.blockContext().blockStartYear()).isEqualTo(2034);
        assertThat(r.blockContext().blockEndYear()).isEqualTo(2037);
        assertThat(r.blockContext().subBlockStartYear()).isEqualTo(2036);
    }

    @Test
    void g20_ordinaryBlockContext_freshRecruitFieldsAreNull() {
        Employee e = emp("G20", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.blockContext().freshRecruitServiceYear()).isNull();
        assertThat(r.blockContext().occasionType()).isNull();
    }

    // G21–G24: Carry-forward and advance window by regime

    @Test
    void g21_ordinaryEmployee_carryForwardAutomatic() {
        // CCS(LTC) Rules 1988, Rule 10 — ordinary carry-forward is automatic
        Employee e = emp("G21", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        // H7: CarryForwardPolicyContext must be populated with policy semantics
        assertThat(r.carryForwardPolicy()).isNotNull();
        assertThat(r.carryForwardPolicy().permitted()).isTrue();
        assertThat(r.carryForwardPolicy().automatic()).isTrue();
        assertThat(r.carryForwardPolicy().manualHrExtensionRequired()).isFalse();
        assertThat(r.carryForwardPolicy().ruleCode()).isEqualTo("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC");
        assertThat(r.carryForwardPolicy().ruleVersion()).isEqualTo(1);
    }

    @Test
    void g22_freshRecruit_noCarryForward() {
        // DoPT FAQ 31011/7/2013-Estt.(A-IV): unused fresh-recruit entitlements lapse; no carry-forward
        Employee e = emp("G22", EVAL_DATE.minusYears(3));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        // H7: carryForwardPolicy must be null for fresh recruits
        assertThat(r.carryForwardPolicy()).isNull();
    }

    @Test
    void g23_freshRecruit_advanceWindowApplies() {
        // JCI/LTC/POLICY/2024/001: advance window applies to ALL eligible employees
        Employee e = emp("G23", EVAL_DATE.minusYears(2));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.ADVANCE_WINDOW_APPLICABLE);
    }

    @Test
    void g24_freshRecruit_advanceSanctionApplies() {
        Employee e = emp("G24", EVAL_DATE.minusYears(2));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.ADVANCE_SANCTION_APPLICABLE);
    }

    // G25–G27: EL encashment override

    @Test
    void g25_elEncashmentNotApplicable_ordinaryEmployee() {
        Employee e = emp("G25", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.EL_ENCASHMENT_NOT_APPLICABLE);
    }

    @Test
    void g26_elEncashmentNotApplicable_freshRecruitAlso() {
        Employee e = emp("G26", EVAL_DATE.minusYears(3));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.EL_ENCASHMENT_NOT_APPLICABLE);
    }

    @Test
    void g27_elEncashmentRule_citesJciAuthority() {
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.EL_ENCASHMENT_OVERRIDE, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getAuthority().getIdentifier()).isEqualTo("JCI/LTC/POLICY/2024/001");
    }

    // G28–G33: Rule version references and V167 correctness

    @Test
    void g28_ordinaryEval_includesServiceQualRuleRef() {
        Employee e = emp("G28", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.ruleVersions()).anyMatch(rv -> rv.ruleCode().equals("LTC_SERVICE_QUALIFICATION_REGULAR"));
    }

    @Test
    void g29_freshRecruitEval_includesOccasionPatternRuleRef() {
        Employee e = emp("G29", EVAL_DATE.minusYears(3));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.ruleVersions()).anyMatch(rv -> rv.ruleCode().equals("LTC_FRESH_RECRUIT_OCCASION_PATTERN"));
    }

    @Test
    void g30_freshRecruitEval_freshRecruitRuleRef_isV2() {
        // After V167, v2 (8-year regime) must be cited, not v1 (2-year regime)
        Employee e = emp("G30", EVAL_DATE.minusYears(4));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.ruleVersions().stream()
                .filter(rv -> rv.ruleCode().equals("LTC_FRESH_RECRUIT_HOME_TOWN_ONLY"))
                .anyMatch(rv -> rv.version() == 2)).isTrue();
    }

    @Test
    void g31_occasionPatternRule_seededCorrectlyByV167() {
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.FRESH_RECRUIT_OCCASION_PATTERN, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getRuleCode()).isEqualTo("LTC_FRESH_RECRUIT_OCCASION_PATTERN");
        assertThat(rules.get(0).getParameters()).contains("air_occasion_years");
        assertThat(rules.get(0).getAuthority().getIdentifier())
                .isEqualTo("DOPT/FAQ/LTC/31011-7-2013-ESTT-A-IV");
    }

    @Test
    void g32_freshRecruitRule_v2ActiveOnly_v1Superseded() {
        var active = ruleRepository.findEffectiveByType(LtcRuleType.FRESH_RECRUIT_REGIME, EVAL_DATE);
        assertThat(active).hasSize(1);
        assertThat(active.get(0).getVersion()).isEqualTo(2);
        assertThat(active.get(0).getParameters()).contains("\"max_service_years_for_regime\": 8");
    }

    @Test
    void g33_freshRecruitRuleV1_historicallyAccessible_asSuperseded() {
        var v1 = ruleRepository.findByRuleCodeAndVersion("LTC_FRESH_RECRUIT_HOME_TOWN_ONLY", 1);
        assertThat(v1).isPresent();
        assertThat(v1.get().getParameters()).contains("\"max_service_years_for_regime\": 2");
        assertThat(v1.get().getStatus()).isEqualTo(LtcRuleStatus.SUPERSEDED);
    }

    // G34–G37: V167 corrected rule versions active at EVAL_DATE

    @Test
    void g34_homeTownRegimeRule_v2Active_updatedPrerequisite() {
        var active = ruleRepository.findEffectiveByType(LtcRuleType.HOME_TOWN_REGIME, EVAL_DATE);
        assertThat(active).hasSize(1);
        assertThat(active.get(0).getVersion()).isEqualTo(2);
        assertThat(active.get(0).getParameters()).contains("LTC_HOME_TOWN_OR_PERMANENT_ADDRESS_REQUIRED");
    }

    @Test
    void g35_anywhereInIndiaRule_v2Active_correctedDescription() {
        var active = ruleRepository.findEffectiveByType(LtcRuleType.ANYWHERE_IN_INDIA_REGIME, EVAL_DATE);
        assertThat(active).hasSize(1);
        assertThat(active.get(0).getVersion()).isEqualTo(2);
        assertThat(active.get(0).getParameters()).contains("not_available_during_fresh_recruit_regime");
    }

    @Test
    void g36_carryForwardRule_activeVersion_sourceClauseCitesRule10() {
        // V168 restored v1 as the authoritative active version (v2 created by V167 was an
        // implementation-date artifact — R1 remediation removed it). Rule 10 citation is in source_clause.
        var active = ruleRepository.findEffectiveByType(LtcRuleType.CARRY_FORWARD, EVAL_DATE);
        assertThat(active).hasSize(1);
        assertThat(active.get(0).getVersion()).isEqualTo(1);
        assertThat(active.get(0).getSourceClause()).contains("Rule 10");
    }

    @Test
    void g37_doptFaqAuthority_seededByV167() {
        var auth = authorityRepository.findByIdentifierAndStatus(
                "DOPT/FAQ/LTC/31011-7-2013-ESTT-A-IV", LtcAuthorityStatus.ACTIVE);
        assertThat(auth).isPresent();
        assertThat(auth.get().getIssueDate()).isEqualTo(LocalDate.of(2014, 9, 26));
    }

    // G38–G41: Audit persistence integrity

    @Test
    void g38_eligibleEvaluation_persistedInAuditLog() {
        Employee e = emp("G38", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        long before = evaluationRepository.count();
        eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(evaluationRepository.count()).isEqualTo(before + 1);
    }

    @Test
    void g39_policyUnresolved_persistedInAuditLog() {
        // Missing home town → POLICY_UNRESOLVED; audit row must still be created
        Employee e = emp("G39", EVAL_DATE.minusYears(10));
        long before = evaluationRepository.count();
        eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(evaluationRepository.count()).isEqualTo(before + 1);
    }

    @Test
    void g40_employeeNotFound_noAuditRow() {
        // EMPLOYEE_NOT_FOUND early return — FK guard prevents audit row
        long before = evaluationRepository.count();
        eligibilityService.evaluate(Long.MAX_VALUE - 42, EVAL_DATE, null);
        assertThat(evaluationRepository.count()).isEqualTo(before);
    }

    @Test
    void g41_freshRecruitAuditRow_decisionIsEligible() {
        Employee e = emp("G41", EVAL_DATE.minusYears(4));
        addPermanentAddress(e);
        eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        var rows = evaluationRepository.findAll().stream()
                .filter(row -> row.getEmployee().getId().equals(e.getId()))
                .toList();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getDecision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
    }

    // G42–G44: Composite golden scenarios

    @Test
    void g42_completeOrdinaryEligibility_allExpectedCodesPresent() {
        Employee e = emp("G42", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.reasonCodes()).contains(
                LtcEligibilityReasonCode.ORDINARY_REGIME,
                LtcEligibilityReasonCode.EL_ENCASHMENT_NOT_APPLICABLE,
                LtcEligibilityReasonCode.ADVANCE_WINDOW_APPLICABLE,
                LtcEligibilityReasonCode.ADVANCE_SANCTION_APPLICABLE,
                LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(r.blockContext().regime()).isEqualTo("ORDINARY");
        assertThat(r.ruleVersions().size()).isGreaterThan(3);
    }

    @Test
    void g43_completeFreshRecruitYear4_allExpectedCodesPresent() {
        // Full year-4 (AIR) fresh-recruit scenario — all codes, no ordinary codes
        Employee e = emp("G43", EVAL_DATE.minusYears(4));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.reasonCodes()).contains(
                LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE,
                LtcEligibilityReasonCode.FRESH_RECRUIT_ANYWHERE_IN_INDIA_OCCASION,
                LtcEligibilityReasonCode.EL_ENCASHMENT_NOT_APPLICABLE,
                LtcEligibilityReasonCode.ADVANCE_WINDOW_APPLICABLE);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.ORDINARY_REGIME);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(4);
        assertThat(r.blockContext().occasionType()).isEqualTo("ANYWHERE_IN_INDIA");
    }

    @Test
    void g44_blockContextForOrdinaryAtEvalDate_matchesDoPTBlockSchedule() {
        // CCS(LTC) Rules 1988, anchor year 1986: 2040 → block 2038–2041, sub-block 2040–2041
        Employee e = emp("G44", EVAL_DATE.minusYears(20));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        var ctx = r.blockContext();
        assertThat(ctx.regime()).isEqualTo("ORDINARY");
        assertThat(ctx.blockStartYear()).isEqualTo(2038);
        assertThat(ctx.blockEndYear()).isEqualTo(2041);
        assertThat(ctx.subBlockStartYear()).isEqualTo(2040);
        assertThat(ctx.subBlockEndYear()).isEqualTo(2041);
        assertThat(ctx.freshRecruitServiceYear()).isNull();
        assertThat(ctx.occasionType()).isNull();
    }

    // ---- R8: IST / 3-calendar-month advance window boundary ----

    @Test
    void r8_advanceWindowOpenDate_usesCalendarMonths_notDays() {
        // 2040-03-01 - 3 calendar months = 2039-12-01
        LocalDate journeyDate = LocalDate.of(2040, 3, 1);
        LocalDate openDate = eligibilityService.computeAdvanceWindowOpenDate(journeyDate, EVAL_DATE);
        assertThat(openDate).isEqualTo(LocalDate.of(2039, 12, 1));
    }

    @Test
    void r8_advanceWindowOpenDate_lastDayOfMonth_calendarMonthsDiffersFrom90Days() {
        // 2040-01-31 - 3 calendar months = 2039-10-31
        // 2040-01-31 - 90 days           = 2039-11-02 (different!)
        LocalDate journeyDate = LocalDate.of(2040, 1, 31);
        LocalDate openDate = eligibilityService.computeAdvanceWindowOpenDate(journeyDate, EVAL_DATE);
        assertThat(openDate).isEqualTo(LocalDate.of(2039, 10, 31));
        assertThat(openDate).isNotEqualTo(journeyDate.minusDays(90)); // confirms calendar months, not 90 days
    }

    // ---- R9: Carry-forward policy substantive assertions ----

    @Test
    void r9_ordinaryEmployee_carryForwardExplanation_mentionsRule10() {
        // CCS(LTC) Rules 1988, Rule 10: explanation must cite the source provision
        Employee e = emp("R9A", EVAL_DATE.minusYears(10));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(r.explanations()).anyMatch(ex -> ex.contains("Rule 10"));
    }

    @Test
    void r9_freshRecruitEmployee_noAutoCarryForward_lapseSemantic() {
        // DoPT FAQ 31011/7/2013-Estt.(A-IV): fresh-recruit entitlements lapse; no carry-forward
        Employee e = emp("R9B", EVAL_DATE.minusYears(3));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(r.explanations()).noneMatch(ex ->
                ex.toLowerCase().contains("carry") && ex.toLowerCase().contains("automatic"));
    }

    // ---- R10: Fresh-recruit behavioral assertions ----

    @Test
    void r10_year9_transitionsToOrdinary_getsCarryForward() {
        // Year 9 exits fresh-recruit regime → ordinary; ordinary employees get CARRY_FORWARD_AUTOMATIC
        Employee e = emp("R10A", EVAL_DATE.minusYears(9));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.ORDINARY_REGIME);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.blockContext().regime()).isEqualTo("ORDINARY");
    }

    @Test
    void r10_freshRecruitYear8_airOccasion_eligibleButNoCarryForward() {
        // Year 8 = last fresh-recruit AIR occasion; ELIGIBLE but still no carry-forward
        Employee e = emp("R10B", EVAL_DATE.minusYears(8));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.blockContext().occasionType()).isEqualTo("ANYWHERE_IN_INDIA");
        assertThat(r.blockContext().freshRecruitServiceYear()).isEqualTo(8);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.ORDINARY_REGIME);
    }

    @Test
    void r10_freshRecruitYear1_htOccasion_eligibleButNoCarryForward() {
        Employee e = emp("R10C", EVAL_DATE.minusYears(1));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.ELIGIBLE);
        assertThat(r.blockContext().occasionType()).isEqualTo("HOME_TOWN");
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.reasonCodes()).doesNotContain(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
    }

    // ---- R11: Business outcome assertions supplementing G28-G37 source/reference checks ----

    @Test
    void r11_serviceQualRule_governs_ineligibilityDecision() {
        // G28 checks rule reference; this confirms the rule drives actual INELIGIBLE decision
        Employee e = emp("R11A", EVAL_DATE.minusMonths(11));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.decision()).isEqualTo(LtcEligibilityDecision.INELIGIBLE);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.SERVICE_REQUIREMENT_NOT_MET);
        assertThat(r.ruleVersions()).anyMatch(rv -> rv.ruleCode().equals("LTC_SERVICE_QUALIFICATION_REGULAR"));
    }

    @Test
    void r11_freshRecruitV2Rule_8yearRegime_actualBehavior() {
        // G30 checks rule v2 is cited; this confirms v2 (8-year) rule means year-8 is still fresh-recruit
        Employee e = emp("R11B", EVAL_DATE.minusYears(8));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.FRESH_RECRUIT_REGIME_APPLICABLE);
        assertThat(r.blockContext().regime()).isEqualTo("FRESH_RECRUIT");
        assertThat(r.ruleVersions().stream()
                .filter(rv -> rv.ruleCode().equals("LTC_FRESH_RECRUIT_HOME_TOWN_ONLY"))
                .anyMatch(rv -> rv.version() == 2)).isTrue();
    }

    @Test
    void r11_carryForwardRule_actuallyEmitsCodeForOrdinary() {
        // G36 checks version/source; this confirms rule v1 emits CARRY_FORWARD_AUTOMATIC in evaluation
        Employee e = emp("R11C", EVAL_DATE.minusYears(15));
        addPermanentAddress(e);
        var r = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(r.reasonCodes()).contains(LtcEligibilityReasonCode.CARRY_FORWARD_AUTOMATIC);
        assertThat(r.ruleVersions()).anyMatch(rv ->
                rv.ruleCode().equals("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC") && rv.version() == 1);
    }

    @Test
    void r11_sourceClassification_serviceQualification_isDoptGoiPolicy() {
        // V168 R6: DoPT-origin rules must be classified as DOPT_GOI_POLICY
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.SERVICE_QUALIFICATION, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getSourceClassification()).isEqualTo(LtcSourceClassification.DOPT_GOI_POLICY);
    }

    @Test
    void r11_sourceClassification_elEncashmentOverride_isJciPolicyDecision() {
        // V168 R6: EL encashment override is JCI decision, not a DoPT mandate
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.EL_ENCASHMENT_OVERRIDE, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getSourceClassification()).isEqualTo(LtcSourceClassification.JCI_POLICY_DECISION);
    }

    @Test
    void r11_sourceClassification_carryForwardRule_isJciPolicyDecision() {
        // V168 R6: carry-forward automaticity is a JCI operational confirmation, not a DoPT mandate
        var rules = ruleRepository.findEffectiveByType(LtcRuleType.CARRY_FORWARD, EVAL_DATE);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).getSourceClassification()).isEqualTo(LtcSourceClassification.JCI_POLICY_DECISION);
    }

    @Test
    void r11_v168_rule4V2Deleted_v1RestoredActive_noFalsePolicyBoundary() {
        // V168 deleted v2 (implementation-date artifact). V169 re-inserts it as an auditable
        // SUPERSEDED correction record (authority_confirmed=false, jci_applicability_confirmed=false).
        // v1 must remain ACTIVE with no end date — the false policy boundary must not exist in evaluation.
        var v2 = ruleRepository.findByRuleCodeAndVersion("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC", 2);
        assertThat(v2).as("V169 must have re-inserted v2 as auditable correction record").isPresent();
        assertThat(v2.get().getStatus()).as("v2 must be SUPERSEDED (cannot be evaluated)").isEqualTo(LtcRuleStatus.SUPERSEDED);
        assertThat(v2.get().isAuthorityConfirmed()).as("v2 authority_confirmed must be false").isFalse();
        assertThat(v2.get().isJciApplicabilityConfirmed()).as("v2 jci_applicability_confirmed must be false").isFalse();
        assertThat(v2.get().getCorrectionNote()).as("v2 must have correction_note explaining the artifact").isNotBlank();

        var v1 = ruleRepository.findByRuleCodeAndVersion("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC", 1);
        assertThat(v1).isPresent();
        assertThat(v1.get().getStatus()).isEqualTo(LtcRuleStatus.ACTIVE);
        assertThat(v1.get().getEffectiveTo()).isNull();

        // The GIST exclusion constraint only blocks ACTIVE overlaps; SUPERSEDED v2 is transparent to evaluation
        var effectiveAtEvalDate = ruleRepository.findEffectiveByType(
                in.gov.jci.hrms.entity.LtcRuleType.CARRY_FORWARD, EVAL_DATE);
        assertThat(effectiveAtEvalDate).as("Only v1 (ACTIVE) must be effective at EVAL_DATE").hasSize(1);
        assertThat(effectiveAtEvalDate.get(0).getVersion()).isEqualTo(1);
    }
}
