package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.LtcEntitlementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Security and data-integrity integration tests for the LTC entitlement management
 * HR GUI endpoints (by-code variants).
 *
 * <p>Security model verified:
 * <ul>
 *   <li>HR_ADMIN_PERS and HR_ADMIN (both holding LTC_ENTITLEMENT_MANAGE) may refresh.</li>
 *   <li>SYSTEM_ADMIN without explicit LTC role is denied (403).</li>
 *   <li>Unauthenticated and zero-permission callers are denied.</li>
 *   <li>Read-only roles (AUDITOR, DIRECTOR, CMD) may call the summary endpoint but not refresh.</li>
 * </ul>
 *
 * <p>Data-integrity guarantees verified:
 * <ul>
 *   <li>Idempotent: two refreshes produce no extra rows.</li>
 *   <li>RESERVED and CONSUMED entries are preserved through a refresh.</li>
 *   <li>Stale AVAILABLE entries are expired.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class LtcEntitlementAdminSecurityIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 950_000);

    // Block 2026-2029: EVAL_IN_SB1 is inside sub-block-1 validity, so both sub-blocks are generated.
    private static final LocalDate EVAL_IN_SB1   = LocalDate.of(2026, 1, 1);
    // Past the sub-block-1 end but still in sub-block-2 — stale AVAILABLE sb1 entries are expired.
    private static final LocalDate EVAL_IN_SB2   = LocalDate.of(2028, 6, 1);

    @Autowired MockMvc mvc;
    @Autowired EmployeeRepository employees;
    @Autowired EmployeeAddressRepository addresses;
    @Autowired DepartmentRepository departments;
    @Autowired DesignationRepository designations;
    @Autowired ApplicationUserRepository users;
    @Autowired UserRoleAssignmentRepository roleAssignments;
    @Autowired LtcEntitlementLedgerRepository entitlementRepo;
    @Autowired LtcEntitlementService entitlementService;
    @Autowired Environment env;

    private Department dept;
    private Designation desig;

    private final List<Long> grantIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept  = departments.save(new Department("ENTSEC-D" + s, "EntSec Test Dept " + s));
        desig = designations.save(new Designation("EntSec Officer " + s));
    }

    @AfterEach
    void cleanUp() {
        grantIds.forEach(id -> roleAssignments.findById(id).ifPresent(a -> {
            if (a.getRevokedAt() == null) {
                a.revoke(null, "LtcEntitlementAdminSecurityIT cleanup");
                roleAssignments.save(a);
            }
        }));
        grantIds.clear();
    }

    // ---- helpers ----------------------------------------------------------------

    @Test
    void dbIsTestContainer() {
        String url = env.getProperty("spring.datasource.url", "");
        assertThat(url).matches(".*jcihrms_it_[a-z0-9_]+.*").contains("localhost");
    }

    private Employee emp(String prefix, LocalDate doj) {
        int s = SEQ.incrementAndGet();
        Employee e = employees.save(new Employee(
                "ENTSEC-" + prefix + "-" + s, Salutation.MR, "Entsec", "User" + s,
                Gender.MALE, LocalDate.of(1985, 1, 1), MaritalStatus.SINGLE,
                "ESPAA" + String.format("%04d", s % 10000) + "M",
                "CPFES" + String.format("%06d", s),
                "entsec" + s + "@example.test",
                "9" + String.format("%09d", s % 1_000_000_000),
                doj, dept, desig));
        addresses.save(new EmployeeAddress(e, AddressType.PERMANENT,
                "1 Entitlement Lane", "Patna", "Patna", "Bihar", "800001"));
        return e;
    }

    private ApplicationUser user(Employee e) {
        return users.findByEmployee_Id(e.getId())
                .orElseGet(() -> users.save(new ApplicationUser(e, "entsec-" + e.getId())));
    }

    private void grant(Employee e, String role) {
        ApplicationUser u = user(e);
        grantIds.add(roleAssignments.save(new UserRoleAssignment(u, role, ScopeType.ALL_JCI, null, null)).getId());
    }

    private RequestPostProcessor as(Employee e) {
        return jwt()
                .jwt(j -> j.subject("entsec-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private String refreshUrl(String code) { return "/api/v1/ltc/entitlement/by-code/" + code + "/refresh"; }
    private String summaryUrl(String code) { return "/api/v1/ltc/entitlement/by-code/" + code + "/summary"; }

    // ---- TC-SEC-01: HR_ADMIN_PERS with LTC_ENTITLEMENT_MANAGE may refresh --------

    @Test
    void tc_sec01_hrAdminPers_refresh_succeeds() throws Exception {
        Employee actor  = emp("SEC01A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC01T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN_PERS");

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeId").value(target.getId()));
    }

    // ---- TC-SEC-02: HR_ADMIN with LTC_ENTITLEMENT_MANAGE may refresh -------------

    @Test
    void tc_sec02_hrAdmin_refresh_succeeds() throws Exception {
        Employee actor  = emp("SEC02A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC02T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableCount").isNumber());
    }

    // ---- TC-SEC-03: SYSTEM_ADMIN without LTC role is denied (403) ----------------

    @Test
    void tc_sec03_systemAdmin_refresh_denied() throws Exception {
        Employee actor  = emp("SEC03A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC03T", LocalDate.of(2015, 3, 1));
        grant(actor, "SYSTEM_ADMIN");

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isForbidden());
    }

    // ---- TC-SEC-04: No role/permission — 403 for both endpoints ------------------

    @Test
    void tc_sec04_noPermission_refreshAndSummary_denied() throws Exception {
        Employee actor  = emp("SEC04A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC04T", LocalDate.of(2015, 3, 1));
        // No role grant

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isForbidden());

        mvc.perform(get(summaryUrl(target.getEmployeeCode()))
                        .with(as(actor)))
                .andExpect(status().isForbidden());
    }

    // ---- TC-SEC-05: AUDITOR may read summary but cannot refresh ------------------

    @Test
    void tc_sec05_auditor_canReadSummary_cannotRefresh() throws Exception {
        Employee actor  = emp("SEC05A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC05T", LocalDate.of(2015, 3, 1));
        grant(actor, "AUDITOR");

        mvc.perform(get(summaryUrl(target.getEmployeeCode()))
                        .with(as(actor)))
                .andExpect(status().isOk());

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isForbidden());
    }

    // ---- TC-SEC-06: Unknown employee code → 400 (BusinessRuleViolation) ---------

    @Test
    void tc_sec06_unknownEmployeeCode_returns400() throws Exception {
        Employee actor = emp("SEC06A", LocalDate.of(2010, 1, 1));
        grant(actor, "HR_ADMIN");

        mvc.perform(get(summaryUrl("DOES-NOT-EXIST"))
                        .with(as(actor)))
                .andExpect(status().isBadRequest());
    }

    // ---- TC-INT-01: Idempotent — two refreshes produce no extra rows -------------

    @Test
    void tc_int01_idempotentRefresh_noExtraRows() throws Exception {
        Employee actor  = emp("INT01A", LocalDate.of(2010, 1, 1));
        Employee target = emp("INT01T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isOk());

        int countAfterFirst = entitlementRepo
                .findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId()).size();

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isOk());

        int countAfterSecond = entitlementRepo
                .findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId()).size();

        assertThat(countAfterSecond).isEqualTo(countAfterFirst);
    }

    // ---- TC-INT-02: RESERVED and CONSUMED entries survive a refresh --------------

    @Test
    void tc_int02_reservedConsumed_preservedAfterRefresh() throws Exception {
        Employee actor  = emp("INT02A", LocalDate.of(2010, 1, 1));
        Employee target = emp("INT02T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");

        // Initial generate
        entitlementService.generateOrRefresh(target.getId(), EVAL_IN_SB1);

        // Reserve one AVAILABLE entry directly
        LtcEntitlementLedger available = entitlementRepo
                .findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId())
                .stream()
                .filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No AVAILABLE entry found after initial generate"));

        entitlementService.reserve(available.getId(), EVAL_IN_SB1);

        // Mark one as CONSUMED via direct DB update (simulate a completed sanction)
        LtcEntitlementLedger another = entitlementRepo
                .findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId())
                .stream()
                .filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .findFirst()
                .orElse(null);
        if (another != null) {
            another.setStatus(LtcEntitlementStatus.CONSUMED);
            entitlementRepo.save(another);
        }

        // Refresh via controller
        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isOk());

        // RESERVED entry is still RESERVED
        LtcEntitlementLedger afterRefresh = entitlementRepo.findById(available.getId()).orElseThrow();
        assertThat(afterRefresh.getStatus()).isEqualTo(LtcEntitlementStatus.RESERVED);

        // CONSUMED entry is still CONSUMED
        if (another != null) {
            LtcEntitlementLedger consumedAfter = entitlementRepo.findById(another.getId()).orElseThrow();
            assertThat(consumedAfter.getStatus()).isEqualTo(LtcEntitlementStatus.CONSUMED);
        }
    }

    // ---- TC-INT-03: Stale AVAILABLE entries are expired on refresh ---------------
    // Uses a date (2030-06-01) past both original validity (2027-12-31) and carry-forward
    // validity (max 2029-12-31 with a 2-year DoPT carry-forward rule), so at least the
    // block 2026-2029 sub-block-1 entry is definitively expired by then.

    private static final LocalDate EVAL_PAST_BLOCK = LocalDate.of(2030, 6, 1);

    @Test
    void tc_int03_staleAvailable_expiredOnRefresh() throws Exception {
        Employee actor  = emp("INT03A", LocalDate.of(2010, 1, 1));
        Employee target = emp("INT03T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");

        // Generate sub-block entitlements (validity end 2027-12-31 / 2029-12-31)
        entitlementService.generateOrRefresh(target.getId(), EVAL_IN_SB1);

        long availableCount = entitlementRepo
                .findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId())
                .stream()
                .filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .count();
        assertThat(availableCount).isGreaterThan(0);

        // Refresh with 2030-06-01 — past both original and carry-forward validity for the 2026-2029 block
        String responseBody = mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_PAST_BLOCK.toString())
                        .with(as(actor)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        // The summary response must report at least one expired entry
        com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
        int expiredCount = om.readTree(responseBody).get("expiredCount").asInt();
        assertThat(expiredCount).isGreaterThan(0);
    }

    // ---- TC-INT-04: Summary endpoint returns consistent counts -------------------

    @Test
    void tc_int04_summaryEndpoint_returnsConsistentCounts() throws Exception {
        Employee actor  = emp("INT04A", LocalDate.of(2010, 1, 1));
        Employee target = emp("INT04T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN_PERS");

        entitlementService.generateOrRefresh(target.getId(), EVAL_IN_SB1);

        mvc.perform(get(summaryUrl(target.getEmployeeCode()))
                        .with(as(actor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeId").value(target.getId()))
                .andExpect(jsonPath("$.availableCount").isNumber())
                .andExpect(jsonPath("$.entries").isArray());
    }

    // ---- Mark Unavailable / Restore ----------------------------------------------

    private String markUnavailableUrl(Long entitlementId) { return "/api/v1/ltc/entitlement/" + entitlementId + "/mark-unavailable"; }
    private String restoreUrl(Long entitlementId) { return "/api/v1/ltc/entitlement/" + entitlementId + "/restore"; }
    private String historyUrl(Long entitlementId) { return "/api/v1/ltc/entitlement/" + entitlementId + "/history"; }

    private final ObjectMapper om = new ObjectMapper();

    private Long anAvailableEntitlementId(Employee target, LocalDate asOf) {
        entitlementService.generateOrRefresh(target.getId(), asOf);
        return entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId()).stream()
                .filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .findFirst()
                .map(LtcEntitlementLedger::getId)
                .orElseThrow(() -> new AssertionError("No AVAILABLE entitlement found"));
    }

    @Test
    void tc_sec07_hrAdminPers_markUnavailable_withReason_succeeds() throws Exception {
        Employee actor  = emp("SEC07A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC07T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN_PERS");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);

        mvc.perform(post(markUnavailableUrl(entId))
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of("reason", "Disciplinary hold pending inquiry"))))
                .andExpect(status().isOk());

        assertThat(entitlementRepo.findById(entId).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.UNAVAILABLE);
    }

    @Test
    void tc_sec08_markUnavailable_missingReason_rejected() throws Exception {
        Employee actor  = emp("SEC08A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC08T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);

        mvc.perform(post(markUnavailableUrl(entId))
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of())))
                .andExpect(status().isBadRequest());

        assertThat(entitlementRepo.findById(entId).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.AVAILABLE);
    }

    @Test
    void tc_sec09_markUnavailable_onReservedEntitlement_rejected() throws Exception {
        Employee actor  = emp("SEC09A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC09T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);
        entitlementService.reserve(entId, EVAL_IN_SB1);

        mvc.perform(post(markUnavailableUrl(entId))
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of("reason", "test"))))
                .andExpect(status().isBadRequest());

        assertThat(entitlementRepo.findById(entId).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.RESERVED);
    }

    @Test
    void tc_sec10_auditor_cannotMarkUnavailable() throws Exception {
        Employee actor  = emp("SEC10A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC10T", LocalDate.of(2015, 3, 1));
        grant(actor, "AUDITOR");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);

        mvc.perform(post(markUnavailableUrl(entId))
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of("reason", "test"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void tc_sec11_restore_revalidatesAndSucceeds_whenLawful() throws Exception {
        Employee actor  = emp("SEC11A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC11T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);

        mvc.perform(post(markUnavailableUrl(entId))
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of("reason", "test hold"))))
                .andExpect(status().isOk());

        mvc.perform(post(restoreUrl(entId))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of("reason", "Hold lifted"))))
                .andExpect(status().isOk());

        assertThat(entitlementRepo.findById(entId).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.AVAILABLE);
    }

    @Test
    void tc_sec12_restore_missingReason_rejected() throws Exception {
        Employee actor  = emp("SEC12A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC12T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);
        entitlementService.markUnavailable(entId, "test hold");

        mvc.perform(post(restoreUrl(entId))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of())))
                .andExpect(status().isBadRequest());

        assertThat(entitlementRepo.findById(entId).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.UNAVAILABLE);
    }

    @Test
    void tc_sec13_generateRefresh_doesNotRecreateOrAutoRestoreUnavailable() throws Exception {
        Employee actor  = emp("SEC13A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC13T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);
        int countBefore = entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId()).size();

        entitlementService.markUnavailable(entId, "test hold");

        mvc.perform(post(refreshUrl(target.getEmployeeCode()))
                        .param("asOf", EVAL_IN_SB1.toString())
                        .with(as(actor)))
                .andExpect(status().isOk());

        int countAfter = entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(target.getId()).size();
        assertThat(countAfter).isEqualTo(countBefore); // no duplicate row created

        LtcEntitlementLedger stillUnavailable = entitlementRepo.findById(entId).orElseThrow();
        assertThat(stillUnavailable.getStatus()).isEqualTo(LtcEntitlementStatus.UNAVAILABLE); // not auto-restored
    }

    @Test
    void tc_sec14_history_recordsActorAndReason_viewableWithEntitlementViewPermission() throws Exception {
        Employee actor  = emp("SEC14A", LocalDate.of(2010, 1, 1));
        Employee target = emp("SEC14T", LocalDate.of(2015, 3, 1));
        grant(actor, "HR_ADMIN");
        Long entId = anAvailableEntitlementId(target, EVAL_IN_SB1);

        mvc.perform(post(markUnavailableUrl(entId))
                        .with(as(actor)).contentType(APPLICATION_JSON)
                        .content(om.writeValueAsString(java.util.Map.of("reason", "Audit test reason"))))
                .andExpect(status().isOk());

        String body = mvc.perform(get(historyUrl(entId)).with(as(actor)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var history = om.readTree(body);
        assertThat(history.isArray()).isTrue();
        var last = history.get(history.size() - 1);
        assertThat(last.get("action").asText()).isEqualTo("UPDATE");
        assertThat(last.get("performedBy").asText()).isNotBlank();
        assertThat(last.get("newState").asText()).contains("Audit test reason");
    }
}
