package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcGovtNotificationRequest;
import in.gov.jci.hrms.dto.LtcGovtNotificationResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LtcGovtNotificationStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcGovtNotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * LTC-9 Government Notification integration tests.
 * Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LtcGovtNotificationIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 700_000);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired LtcGovtNotificationService notificationService;
    @Autowired LtcEntitlementLedgerRepository entitlementRepo;
    @Autowired LtcGovtNotificationRepository notificationRepo;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment env;

    private Department dept;
    private Designation desig;
    private Long makerUserId;
    private Long checkerUserId;
    private Employee makerEmployee;
    private Employee checkerEmployee;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = deptRepo.save(new Department("GN-D" + n, "GN Dept " + n));
        desig = designationRepo.save(new Designation("GN Officer " + n));

        makerEmployee = mkEmployee("MAKER", n);
        ApplicationUser makerUser = userRepo.save(new ApplicationUser(makerEmployee, "gn-maker-" + n));
        makerUserId = makerUser.getId();
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                makerUserId, "HR_ADMIN_PERS", "ALL_JCI", null);
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN_PERS", "LTC_GOVT_NOTIFICATION_SUBMIT");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN_PERS", "LTC_POLICY_VIEW");

        checkerEmployee = mkEmployee("CHECKER", n);
        ApplicationUser checkerUser = userRepo.save(new ApplicationUser(checkerEmployee, "gn-checker-" + n));
        checkerUserId = checkerUser.getId();
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                checkerUserId, "HR_ADMIN", "ALL_JCI", null);
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_GOVT_NOTIFICATION_APPROVE");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_POLICY_VIEW");
    }

    private Employee mkEmployee(String tag, int n) {
        Employee e = new Employee("GN-" + tag + n, "Test" + n, tag,
                n + tag + "@gn.test", LocalDate.of(1985, 3, 15), dept, desig);
        String tagPan = (tag + "XXXXX").substring(0, 5).toUpperCase();
        e.setPanNumber(tagPan + String.format("%04d", n % 10000) + "G");
        e.setCpfAcNo("CPF-GN-" + tag + n);
        return employeeRepo.save(e);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asMaker() {
        return jwt().jwt(j -> j.subject("gn-maker").claim("employee_id", makerEmployee.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN_PERS")));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asChecker() {
        return jwt().jwt(j -> j.subject("gn-checker").claim("employee_id", checkerEmployee.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN")));
    }

    private LtcGovtNotificationRequest buildRequest(String suffix) {
        LtcGovtNotificationRequest req = new LtcGovtNotificationRequest();
        req.setNotificationNo("DoPT/2026/" + suffix);
        req.setNotificationDate(LocalDate.of(2026, 3, 15));
        req.setTitle("LTC relaxation during COVID " + suffix);
        req.setIssuingAuthority("Department of Personnel and Training");
        req.setEffectiveFrom(LocalDate.of(2026, 4, 1));
        req.setEffectiveTo(LocalDate.of(2027, 3, 31));
        req.setApplicability("All Central Government employees");
        req.setAffectedBlockStartYear(2026);
        req.setAffectedBlockEndYear(2029);
        req.setNatureOfRelaxation("Block period carry-forward extended by one year due to pandemic.");
        req.setDocumentRef("https://dopt.gov.in/circular/" + suffix);
        req.setJustification("Government order received on " + suffix);
        return req;
    }

    // ── DB isolation ───────────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ── tc_gn01: submit creates a SUBMITTED notification with ref ─────────────

    @Test
    void tc_gn01_submitCreatesSubmittedWithRef() {
        LtcGovtNotificationResponse resp = notificationService.submit(buildRequest("001"), makerUserId);

        assertThat(resp.getStatus()).isEqualTo("SUBMITTED");
        assertThat(resp.getNotificationRef()).startsWith("LTC-GN/");
        assertThat(resp.getSubmittedBy()).isEqualTo(makerUserId);
        assertThat(resp.getNotificationNo()).isEqualTo("DoPT/2026/001");
    }

    // ── tc_gn02: approve by checker succeeds ──────────────────────────────────

    @Test
    void tc_gn02_checkerApproves() {
        LtcGovtNotificationResponse submitted = notificationService.submit(buildRequest("002"), makerUserId);
        LtcGovtNotificationResponse approved = notificationService.approve(submitted.getId(), checkerUserId, "Looks good");

        assertThat(approved.getStatus()).isEqualTo("APPROVED");
        assertThat(approved.getReviewedBy()).isEqualTo(checkerUserId);
        assertThat(approved.getReviewRemarks()).isEqualTo("Looks good");
    }

    // ── tc_gn03: reject by checker succeeds ───────────────────────────────────

    @Test
    void tc_gn03_checkerRejects() {
        LtcGovtNotificationResponse submitted = notificationService.submit(buildRequest("003"), makerUserId);
        LtcGovtNotificationResponse rejected = notificationService.reject(submitted.getId(), checkerUserId, "Missing reference");

        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getReviewRemarks()).isEqualTo("Missing reference");
    }

    // ── tc_gn04: self-approval blocked ────────────────────────────────────────

    @Test
    void tc_gn04_selfApprovalBlocked() {
        LtcGovtNotificationResponse submitted = notificationService.submit(buildRequest("004"), makerUserId);

        assertThatThrownBy(() -> notificationService.approve(submitted.getId(), makerUserId, "self"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("self-approval");
    }

    // ── tc_gn05: revoke an approved notification ──────────────────────────────

    @Test
    void tc_gn05_revokeApproved() {
        LtcGovtNotificationResponse submitted = notificationService.submit(buildRequest("005"), makerUserId);
        notificationService.approve(submitted.getId(), checkerUserId, "OK");

        LtcGovtNotificationResponse revoked = notificationService.revoke(submitted.getId(), checkerUserId, "Withdrawn by ministry");

        assertThat(revoked.getStatus()).isEqualTo("REVOKED");
        assertThat(revoked.getRevocationRemarks()).isEqualTo("Withdrawn by ministry");
        assertThat(revoked.getRevokedBy()).isEqualTo(checkerUserId);
    }

    // ── tc_gn06: amend preserves original as SUPERSEDED ──────────────────────

    @Test
    void tc_gn06_amendSupersedesOriginal() {
        LtcGovtNotificationResponse submitted = notificationService.submit(buildRequest("006"), makerUserId);
        LtcGovtNotificationResponse approved = notificationService.approve(submitted.getId(), checkerUserId, "OK");

        LtcGovtNotificationRequest amendment = buildRequest("006-AMEND");
        LtcGovtNotificationResponse amended = notificationService.amend(approved.getId(), amendment, makerUserId);

        assertThat(amended.getStatus()).isEqualTo("SUBMITTED");
        assertThat(amended.getNotificationNo()).isEqualTo("DoPT/2026/006-AMEND");

        // Original must be SUPERSEDED
        LtcGovtNotificationResponse original = notificationService.get(approved.getId());
        assertThat(original.getStatus()).isEqualTo("SUPERSEDED");
    }

    // ── tc_gn07: no extra entitlement created ────────────────────────────────

    @Test
    void tc_gn07_noExtraEntitlementOnApproval() {
        long countBefore = entitlementRepo.count();

        LtcGovtNotificationResponse submitted = notificationService.submit(buildRequest("007"), makerUserId);
        notificationService.approve(submitted.getId(), checkerUserId, "OK");

        long countAfter = entitlementRepo.count();
        assertThat(countAfter).isEqualTo(countBefore);
    }

    // ── tc_gn08: listEffective returns only APPROVED within date ─────────────

    @Test
    void tc_gn08_listEffectiveFiltersCorrectly() {
        LtcGovtNotificationResponse s1 = notificationService.submit(buildRequest("008a"), makerUserId);
        notificationService.approve(s1.getId(), checkerUserId, "OK");

        LtcGovtNotificationResponse s2 = notificationService.submit(buildRequest("008b"), makerUserId);
        // s2 stays SUBMITTED (not approved)

        List<LtcGovtNotificationResponse> effective =
                notificationService.listEffective(LocalDate.of(2026, 6, 1));

        // Only APPROVED ones within effective date range
        assertThat(effective).extracting(LtcGovtNotificationResponse::getStatus)
                .containsOnly("APPROVED");
        assertThat(effective.stream().anyMatch(n -> n.getId().equals(s2.getId()))).isFalse();
    }

    // ── tc_gn09: HTTP endpoint requires LTC_GOVT_NOTIFICATION_SUBMIT ─────────

    @Test
    void tc_gn09_submitEndpointRequiresPermission() throws Exception {
        // No permissions → 403
        mvc.perform(post("/api/v1/ltc/govt-notifications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(buildRequest("009-NOAUTH")))
                .with(jwt().jwt(j -> j.subject("nobody"))))
                .andExpect(status().isForbidden());
    }

    // ── tc_gn10: list endpoint paginates ─────────────────────────────────────

    @Test
    void tc_gn10_listPaginates() throws Exception {
        mvc.perform(get("/api/v1/ltc/govt-notifications")
                .param("page", "0").param("size", "10")
                .with(asChecker()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }
}
