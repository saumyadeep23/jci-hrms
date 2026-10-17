package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcChangeRequestDto;
import in.gov.jci.hrms.entity.LtcAuthorityStatus;
import in.gov.jci.hrms.entity.LtcChangeRequestStatus;
import in.gov.jci.hrms.entity.LtcChangeRequestType;
import in.gov.jci.hrms.entity.LtcEligibilityDecision;
import in.gov.jci.hrms.entity.LtcEligibilityReasonCode;
import in.gov.jci.hrms.entity.LtcPolicyAuthority;
import in.gov.jci.hrms.entity.LtcPolicyRule;
import in.gov.jci.hrms.entity.LtcRuleStatus;
import in.gov.jci.hrms.entity.LtcRuleType;
import in.gov.jci.hrms.entity.LtcSpecialDispensation;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.AddressType;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LTC-1 Policy Admin Service integration tests (R5 — atomic approval execution).
 * Uses Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class LtcPolicyAdminIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 600_000);
    private static final LocalDate EVAL_DATE = LocalDate.of(2040, 6, 1);

    @Autowired private LtcPolicyAdminService adminService;
    @Autowired private LtcEligibilityService eligibilityService;
    @Autowired private LtcPolicyRuleRepository ruleRepository;
    @Autowired private LtcPolicyAuthorityRepository authorityRepository;
    @Autowired private LtcSpecialDispensationRepository dispensationRepository;
    @Autowired private LtcPolicyChangeRequestRepository changeRequestRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private EmployeeAddressRepository addressRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Environment env;

    private LtcPolicyAuthority jciAuthority;
    private LtcPolicyAuthority doptAuthority;
    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("LTC-PA-D" + s, "LTC Admin Test Dept " + s));
        desig = designationRepository.save(new Designation("LTC Admin Officer " + s));
        jciAuthority = authorityRepository.findByIdentifierAndStatus(
                "JCI/LTC/POLICY/2024/001", LtcAuthorityStatus.ACTIVE)
                .orElseThrow(() -> new IllegalStateException("JCI policy authority not seeded by V165"));
        doptAuthority = authorityRepository.findByIdentifierAndStatus(
                "DOPT/LTC/RULES/CCS(LTC)RULES1988", LtcAuthorityStatus.ACTIVE)
                .orElseThrow(() -> new IllegalStateException("DoPT authority not seeded by V165"));
    }

    private Employee emp(String prefix) {
        int salt = SEQ.incrementAndGet();
        return employeeRepository.save(new Employee(
                "LTC-PA-" + prefix + "-" + salt, "Test", "LtcPa" + salt,
                "ltcpa" + salt + "@example.test", EVAL_DATE.minusYears(10), dept, desig));
    }

    private void addPermanentAddress(Employee e) {
        addressRepository.save(new EmployeeAddress(e, AddressType.PERMANENT,
                "PA Block", "Mumbai", "Mumbai", "Maharashtra", "400001"));
    }

    // ---------------------------------------------------------------- ADD_RULE

    @Test
    void addRule_approval_createsActiveRule() {
        int salt = SEQ.incrementAndGet();
        String ruleCode = "LTC_PA_TEST_RULE_" + salt;
        String payload = String.format("""
                {"rule_code":"%s","rule_type":"OTHER",
                 "authority_id":%d,"title":"Test Rule %d",
                 "effective_from":"2045-01-01",
                 "authority_confirmed":true,"jci_applicability_confirmed":true,
                 "parameters":"{}","human_description":"Admin IT test rule %d",
                 "source_classification":"JCI_POLICY_DECISION"}
                """, ruleCode, jciAuthority.getId(), salt, salt);

        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.ADD_RULE, null, null, null, payload, "Admin IT test");
        var req = adminService.submitRequest(dto, 101L);
        adminService.approveRequest(req.id(), 202L, "Approved");

        var created = ruleRepository.findEffectiveByType(LtcRuleType.OTHER, LocalDate.of(2045, 6, 1))
                .stream().filter(r -> r.getRuleCode().equals(ruleCode)).findFirst();
        assertThat(created).isPresent();
        assertThat(created.get().getStatus()).isEqualTo(LtcRuleStatus.ACTIVE);
        assertThat(created.get().getApprovedBy()).isEqualTo(202L);
        assertThat(created.get().getEffectiveFrom()).isEqualTo(LocalDate.of(2045, 1, 1));
    }

    // ---------------------------------------------------------------- AMEND_RULE

    @Test
    void amendRule_approval_supersedesOldAndCreatesNewVersion() {
        // Use an ephemeral rule created just for this test so we don't disturb seeded rules
        int salt = SEQ.incrementAndGet();
        String ruleCode = "LTC_PA_AMEND_" + salt;
        LtcPolicyRule original = new LtcPolicyRule();
        original.setRuleCode(ruleCode);
        original.setRuleType(LtcRuleType.OTHER);
        original.setAuthority(jciAuthority);
        original.setTitle("Original Rule " + salt);
        original.setVersion(1);
        original.setEffectiveFrom(LocalDate.of(2040, 1, 1));
        original.setStatus(LtcRuleStatus.ACTIVE);
        original.setAuthorityConfirmed(true);
        original.setJciApplicabilityConfirmed(true);
        original.setParameters("{}");
        original.setHumanDescription("Original description");
        original.setSubmittedBy(0L);
        original = ruleRepository.save(original);

        String payload = String.format("""
                {"effective_from":"2046-01-01","title":"Amended Rule %d",
                 "parameters":"{\\"amended\\":true}","human_description":"Amended description",
                 "source_classification":"JCI_POLICY_DECISION"}
                """, salt);
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.AMEND_RULE, null, original.getId(), null, payload, "Amendment test");
        var req = adminService.submitRequest(dto, 101L);
        adminService.approveRequest(req.id(), 202L, "Approved");

        var oldRule = ruleRepository.findByRuleCodeAndVersion(ruleCode, 1);
        assertThat(oldRule).isPresent();
        assertThat(oldRule.get().getStatus()).isEqualTo(LtcRuleStatus.SUPERSEDED);
        assertThat(oldRule.get().getEffectiveTo()).isEqualTo(LocalDate.of(2045, 12, 31));
        assertThat(oldRule.get().getSupersededAt()).isNotNull();

        var newRule = ruleRepository.findByRuleCodeAndVersion(ruleCode, 2);
        assertThat(newRule).isPresent();
        assertThat(newRule.get().getStatus()).isEqualTo(LtcRuleStatus.ACTIVE);
        assertThat(newRule.get().getEffectiveFrom()).isEqualTo(LocalDate.of(2046, 1, 1));
        assertThat(newRule.get().getTitle()).isEqualTo("Amended Rule " + salt);
    }

    // ---------------------------------------------------------------- REVOKE_RULE

    @Test
    void revokeRule_approval_marksRuleRevoked() {
        int salt = SEQ.incrementAndGet();
        LtcPolicyRule ruleToRevoke = new LtcPolicyRule();
        ruleToRevoke.setRuleCode("LTC_PA_REVOKE_" + salt);
        ruleToRevoke.setRuleType(LtcRuleType.OTHER);
        ruleToRevoke.setAuthority(jciAuthority);
        ruleToRevoke.setTitle("Rule to Revoke " + salt);
        ruleToRevoke.setVersion(1);
        ruleToRevoke.setEffectiveFrom(LocalDate.of(2040, 1, 1));
        ruleToRevoke.setStatus(LtcRuleStatus.ACTIVE);
        ruleToRevoke.setAuthorityConfirmed(true);
        ruleToRevoke.setJciApplicabilityConfirmed(true);
        ruleToRevoke.setParameters("{}");
        ruleToRevoke.setHumanDescription("To revoke");
        ruleToRevoke.setSubmittedBy(0L);
        ruleToRevoke = ruleRepository.save(ruleToRevoke);

        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.REVOKE_RULE, null, ruleToRevoke.getId(), null,
                "{\"business_effective_to\":\"2045-12-31\"}", "Revocation test");
        var req = adminService.submitRequest(dto, 101L);
        adminService.approveRequest(req.id(), 202L, "Revoked");

        var revoked = ruleRepository.findById(ruleToRevoke.getId());
        assertThat(revoked).isPresent();
        assertThat(revoked.get().getStatus()).isEqualTo(LtcRuleStatus.REVOKED);
        // H1: revokedAt is the system lifecycle timestamp; effectiveTo is the business-policy end date
        assertThat(revoked.get().getRevokedAt()).as("revokedAt must be set (system lifecycle timestamp)").isNotNull();
        assertThat(revoked.get().getEffectiveTo()).as("effectiveTo must be the business-effective date from payload")
                .isEqualTo(java.time.LocalDate.of(2045, 12, 31));
        assertThat(revoked.get().getSupersededAt()).as("supersededAt must NOT be set on REVOKED rules (only on SUPERSEDED)").isNull();
    }

    // ---------------------------------------------------------------- Self-approval guard

    @Test
    void approveRequest_selfApproval_throws() {
        int salt = SEQ.incrementAndGet();
        String payload = String.format(
                "{\"rule_code\":\"LTC_SELF_APPROVE_%d\",\"rule_type\":\"OTHER\","
                + "\"authority_id\":%d,\"title\":\"SA Test\","
                + "\"effective_from\":\"2045-01-01\",\"parameters\":\"{}\","
                + "\"human_description\":\"SA test\"}",
                salt, jciAuthority.getId());
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.ADD_RULE, null, null, null, payload, "Self approve test");
        var req = adminService.submitRequest(dto, 101L);
        assertThatThrownBy(() -> adminService.approveRequest(req.id(), 101L, "Self"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("SELF_APPROVAL_PROHIBITED");
    }

    // ---------------------------------------------------------------- Rejected request does not execute payload

    @Test
    void rejectRequest_doesNotExecutePayload_noRuleCreated() {
        int salt = SEQ.incrementAndGet();
        String ruleCode = "LTC_PA_REJECTED_" + salt;
        String payload = String.format(
                "{\"rule_code\":\"%s\",\"rule_type\":\"OTHER\","
                + "\"authority_id\":%d,\"title\":\"Rejected Rule\","
                + "\"effective_from\":\"2045-01-01\",\"parameters\":\"{}\","
                + "\"human_description\":\"Should not be created\"}",
                ruleCode, jciAuthority.getId());
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.ADD_RULE, null, null, null, payload, "Will be rejected");
        var req = adminService.submitRequest(dto, 101L);
        adminService.rejectRequest(req.id(), 202L, "Not needed");

        var reqAfter = adminService.getRequest(req.id());
        assertThat(reqAfter.status()).isEqualTo(LtcChangeRequestStatus.REJECTED);
        assertThat(ruleRepository.findByRuleCodeAndVersion(ruleCode, 1)).isEmpty();
    }

    // ---------------------------------------------------------------- ADD_DISPENSATION + active dispensation evaluation

    @Test
    void addDispensation_approval_dispensationAppearsInActiveEvaluation() {
        int salt = SEQ.incrementAndGet();
        // Add a dispensation active during EVAL_DATE
        String payload = String.format("""
                {"scheme_ref":"LTC-DISP-%d","title":"Test Dispensation %d",
                 "authority_id":%d,"effective_from":"2039-01-01","effective_to":"2041-12-31",
                 "applicability":"All employees","rule_effect":"Test dispensation effect",
                 "effect_type":"INFORMATIONAL"}
                """, salt, salt, jciAuthority.getId());
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.ADD_DISPENSATION, null, null, null, payload, "Add dispensation IT test");
        var req = adminService.submitRequest(dto, 101L);
        adminService.approveRequest(req.id(), 202L, "Approved");

        var active = dispensationRepository.findActiveAsOf(EVAL_DATE);
        assertThat(active).anyMatch(d -> d.getSchemeRef().equals("LTC-DISP-" + salt));
    }

    // ---------------------------------------------------------------- REVOKE_DISPENSATION

    @Test
    void revokeDispensation_approval_marksDispensationRevoked() {
        int salt = SEQ.incrementAndGet();
        // First create a dispensation directly
        LtcSpecialDispensation d = new LtcSpecialDispensation();
        d.setSchemeRef("LTC-REVOKE-D-" + salt);
        d.setTitle("To Revoke Dispensation " + salt);
        d.setAuthority(jciAuthority);
        d.setEffectiveFrom(LocalDate.of(2039, 1, 1));
        d.setEffectiveTo(LocalDate.of(2042, 12, 31));
        d.setRuleEffect("Test revoke effect");
        d.setStatus(LtcAuthorityStatus.ACTIVE);
        d.setSubmittedBy(0L);
        d = dispensationRepository.save(d);

        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.REVOKE_DISPENSATION, null, null, d.getId(), "{}", "Revoke dispensation IT test");
        var req = adminService.submitRequest(dto, 101L);
        adminService.approveRequest(req.id(), 202L, "Revoked");

        var revoked = dispensationRepository.findById(d.getId());
        assertThat(revoked).isPresent();
        assertThat(revoked.get().getStatus()).isEqualTo(LtcAuthorityStatus.REVOKED);
    }

    // ---------------------------------------------------------------- Zero eligible rules → POLICY_UNRESOLVED

    @Test
    void afterRevokeRule_eligibilityEngine_returnsUnresolved() {
        // Find the service qualification rule and verify revocation → POLICY_UNRESOLVED for eligibility
        // Note: revoke then evaluate within same transaction — Testcontainers test-scoped DB only.
        var sqRules = ruleRepository.findEffectiveByType(LtcRuleType.SERVICE_QUALIFICATION, EVAL_DATE);
        assertThat(sqRules).hasSize(1);
        LtcPolicyRule sqRule = sqRules.get(0);

        // Revoke via maker-checker
        var dto = new LtcChangeRequestDto(
                LtcChangeRequestType.REVOKE_RULE, null, sqRule.getId(), null,
                "{\"business_effective_to\":\"2044-12-31\"}", "Revoke for zero-rule test");
        var req = adminService.submitRequest(dto, 101L);
        adminService.approveRequest(req.id(), 202L, "Approved for test");

        // Verify the rule is now revoked
        var afterRevoke = ruleRepository.findById(sqRule.getId());
        assertThat(afterRevoke.get().getStatus()).isEqualTo(LtcRuleStatus.REVOKED);

        // Eligibility evaluation must now be POLICY_UNRESOLVED (no effective SERVICE_QUALIFICATION rule)
        Employee e = emp("ZeroRule");
        addPermanentAddress(e);
        var result = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.POLICY_UNRESOLVED);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.RULE_NOT_EFFECTIVE);
    }

    // ---------------------------------------------------------------- Conflicting dispensations → POLICY_UNRESOLVED

    @Test
    void multipleActiveDispensations_eligibilityEngine_returnsUnresolved() {
        int salt = SEQ.incrementAndGet();
        // Create two overlapping dispensations directly
        LtcSpecialDispensation d1 = makeDispensation("LTC-CONF-1-" + salt, LocalDate.of(2039, 1, 1), LocalDate.of(2041, 12, 31));
        LtcSpecialDispensation d2 = makeDispensation("LTC-CONF-2-" + salt, LocalDate.of(2040, 1, 1), LocalDate.of(2042, 12, 31));
        dispensationRepository.save(d1);
        dispensationRepository.save(d2);

        Employee e = emp("ConflictDisp");
        addPermanentAddress(e);
        var result = eligibilityService.evaluate(e.getId(), EVAL_DATE, null);
        assertThat(result.decision()).isEqualTo(LtcEligibilityDecision.POLICY_UNRESOLVED);
        assertThat(result.reasonCodes()).contains(LtcEligibilityReasonCode.SPECIAL_DISPENSATION_UNRESOLVED);
    }

    // ---- H6: Proof of Testcontainers database isolation ----

    @Test
    void ltcAdminIT_proofOfTestDatabaseIsolation() {
        String url = env.getProperty("spring.datasource.url", "");
        assertThat(url)
                .as("Integration tests must run against an isolated jcihrms_it_* database, not jcihrms")
                .matches(".*jcihrms_it_[a-z0-9_]+.*");
        Integer major = jdbc.queryForObject(
                "SELECT current_setting('server_version_num')::int / 10000", Integer.class);
        assertThat(major).as("Must use PostgreSQL 16 Testcontainer").isGreaterThanOrEqualTo(16);
    }

    private LtcSpecialDispensation makeDispensation(String schemeRef, LocalDate from, LocalDate to) {
        LtcSpecialDispensation d = new LtcSpecialDispensation();
        d.setSchemeRef(schemeRef);
        d.setTitle("Conflict Test Dispensation " + schemeRef);
        d.setAuthority(jciAuthority);
        d.setEffectiveFrom(from);
        d.setEffectiveTo(to);
        d.setRuleEffect("Test conflict effect");
        d.setStatus(LtcAuthorityStatus.ACTIVE);
        d.setSubmittedBy(0L);
        return d;
    }
}
