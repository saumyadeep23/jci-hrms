package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.LeaveBalanceReconciliationRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.LeavePolicyFixture;
import in.gov.jci.hrms.service.LeaveReconciliationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Historical-balance reconciliation over HTTP with the real SecurityConfig and DB-backed RBAC + scope (ALL_JCI / OFFICE / HO / SELF / REGION): permission per action, maker-checker at the API,
 * per-employee scope (BOLA) on reads, transitions, lists and bulk rows. All employees and offices are synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LeaveReconciliationAdminSecurityIT extends LeavePolicyFixture {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository roleAssignments;
    @Autowired RegionalOfficeRepository offices; @Autowired LeaveReconciliationService recon; @Autowired LeaveBalanceReconciliationRepository reconRepo;
    private final List<Long> grants = new ArrayList<>();
    private Employee user, sysAdmin, makerAll, adminAll, dual, adminOffice1, makerOffice1, adminHo, adminRegion, adminSelf;
    private Employee subject1, subject2, subjectHo;
    private Long rec1, rec2, recHo;
    private RegionalOffice ro1;

    @BeforeEach void setUp() {
        ro1 = offices.save(new RegionalOffice(officeCode(), "Recon RO A " + seq, "State", CityClass.X, true));
        RegionalOffice ro2 = offices.save(new RegionalOffice(officeCode(), "Recon RO B " + seq, "State", CityClass.X, true));
        RegionalOffice ho = new RegionalOffice(officeCode(), "Recon HO " + seq, "State", CityClass.X, true); ho.setOfficeType(OfficeType.HEAD_OFFICE); ho = offices.save(ho);

        user = regular("QU", Gender.MALE); sysAdmin = regular("QS", Gender.FEMALE); makerAll = regular("QM", Gender.MALE); adminAll = regular("QA", Gender.FEMALE); dual = regular("QD", Gender.MALE);
        // Office-access scope enforcement (V270): OFFICE/REGION/HO are resolved from the grantee's
        // OWN current posting, not a scope_value - so these four must actually be posted at the
        // office their scope is meant to reach.
        adminOffice1 = at(regular("QO", Gender.MALE), ro1); makerOffice1 = at(regular("QP", Gender.FEMALE), ro1);
        adminHo = at(regular("QH", Gender.MALE), ho); adminRegion = at(regular("QR", Gender.FEMALE), ro1); adminSelf = regular("QF", Gender.MALE);
        grant(user, "USER", ScopeType.ALL_JCI, null); grant(sysAdmin, "SYSTEM_ADMIN", ScopeType.ALL_JCI, null);
        grant(makerAll, "HR_MAKER_PERS", ScopeType.ALL_JCI, null); grant(adminAll, "HR_ADMIN_PERS", ScopeType.ALL_JCI, null);
        grant(dual, "HR_MAKER_PERS", ScopeType.ALL_JCI, null); grant(dual, "HR_ADMIN_PERS", ScopeType.ALL_JCI, null);
        grant(adminOffice1, "HR_ADMIN_PERS", ScopeType.OFFICE, null); grant(makerOffice1, "HR_MAKER_PERS", ScopeType.OFFICE, null);
        grant(adminHo, "HR_ADMIN_PERS", ScopeType.HO, null); grant(adminRegion, "HR_ADMIN_PERS", ScopeType.REGION, null); grant(adminSelf, "HR_ADMIN_PERS", ScopeType.SELF, null);

        subject1 = at(regular("QX", Gender.MALE), ro1); subject2 = at(regular("QY", Gender.FEMALE), ro2); subjectHo = at(regular("QZ", Gender.MALE), ho);
        rec1 = prepared(subject1); rec2 = prepared(subject2); recHo = prepared(subjectHo);
    }

    @AfterEach void cleanUp() {
        tx.executeWithoutResult(s -> grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "reconciliation admin IT cleanup"); roleAssignments.save(a); } })));
    }

    /** ro_master.ro_code is a two-digit code; the high range keeps these synthetic offices clear of any other fixture. */
    private static final java.util.concurrent.atomic.AtomicInteger OFFICE = new java.util.concurrent.atomic.AtomicInteger(60);
    private static String officeCode() { return String.format("%02d", OFFICE.getAndIncrement()); }

    private void grant(Employee e, String role, ScopeType scope, Long scopeValue) {
        ApplicationUser u = users.findByEmployee_Id(e.getId()).orElseGet(() -> users.save(new ApplicationUser(e, "lr-" + seq + "-" + e.getId())));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, scope, scopeValue, null)).getId());
    }

    private Employee at(Employee e, RegionalOffice office) { e.setRegionalOffice(office); return employees.save(e); }

    private Long prepared(Employee subject) {
        Long id = tx.execute(s -> reconRepo.saveAndFlush(new LeaveBalanceReconciliation(subject, type("EL"), 2026)).getId());
        recon.prepare(id, makerAll.getId());
        return id;
    }

    private RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("lr-" + e.getId()).claim("employee_id", e.getId())).authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private static final String CERTIFY = "{\"certifiedValue\":25.5,\"takeOnAsOfDate\":\"2026-01-01\",\"evidenceReference\":\"HR statement 7/2026\"}";

    private Set<Long> ids(String url, Employee caller) throws Exception {
        JsonNode rows = json.readTree(mvc.perform(get(url).with(as(caller))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        Set<Long> out = new HashSet<>(); for (JsonNode r : rows) out.add(r.get("id").asLong()); return out;
    }

    // ---- TEST 24: RBAC ---------------------------------------------------------------------------------------------------------------------------

    @Test void t24_everyActionNeedsItsOwnPermission_sysAdminAndPlainUsersHaveNone() throws Exception {
        mvc.perform(get("/api/leave-reconciliation/" + rec1)).andExpect(status().isUnauthorized());
        for (Employee denied : List.of(user, sysAdmin)) {
            mvc.perform(get("/api/leave-reconciliation/" + rec1).with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(get("/api/leave-reconciliation/report/unreconciled").with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/prepare").with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/verify").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY)).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/return").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/activate").with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/bulk/import").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content("[]")).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/bulk/preview").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content("[]")).andExpect(status().isForbidden());
        }
        // the maker prepares / imports but can neither certify nor activate
        mvc.perform(get("/api/leave-reconciliation/" + rec1).with(as(makerAll))).andExpect(status().isOk());
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/verify").with(as(makerAll)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY)).andExpect(status().isForbidden());
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/activate").with(as(makerAll))).andExpect(status().isForbidden());
        // the checker certifies / activates but cannot prepare or import
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/prepare").with(as(adminAll))).andExpect(status().isForbidden());
        mvc.perform(post("/api/leave-reconciliation/bulk/import").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content("[]")).andExpect(status().isForbidden());
        assertThat(dbStatus(rec1)).isEqualTo("RECONCILIATION_REQUIRED");
    }

    @Test void t24_fullHttpFlow_makerChecker_activation_idempotent_noInternalIdsExposed() throws Exception {
        // a person holding both roles still cannot certify what they prepared (permission is not separation of duties)
        Employee subject = regular("QW", Gender.MALE);
        Long own = tx.execute(s -> reconRepo.saveAndFlush(new LeaveBalanceReconciliation(subject, type("HPL"), 2026)).getId());
        mvc.perform(post("/api/leave-reconciliation/" + own + "/prepare").with(as(dual))).andExpect(status().isOk());
        mvc.perform(post("/api/leave-reconciliation/" + own + "/verify").with(as(dual)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY)).andExpect(status().isBadRequest());
        assertThat(dbStatus(own)).isEqualTo("RECONCILIATION_REQUIRED");
        mvc.perform(post("/api/leave-reconciliation/" + own + "/verify").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY)).andExpect(status().isOk());

        // the independent checker certifies rec1; the response shows codes, provenance and no internal ids
        JsonNode v = json.readTree(mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/verify").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(v.get("status").asText()).isEqualTo("VERIFIED");
        assertThat(v.get("employeeCode").asText()).isEqualTo(subject1.getEmployeeCode());
        assertThat(v.get("openingBalance").decimalValue()).isEqualByComparingTo("25.5");
        assertThat(v.get("takeOnAsOfDate").asText()).isEqualTo("2026-01-01");
        assertThat(v.get("preparedBy").asText()).isEqualTo(makerAll.getEmployeeCode());
        assertThat(v.get("certifiedBy").asText()).isEqualTo(adminAll.getEmployeeCode());
        assertThat(v.has("employeeId") || v.has("employee_id") || v.has("employee")).as("no internal id / entity graph").isFalse();
        assertThat(ids("/api/leave-reconciliation/report/verified-not-activated", adminAll)).contains(rec1);

        JsonNode a1 = json.readTree(mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/activate").with(as(adminAll))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(a1.get("status").asText()).isEqualTo("UNIFIED_ACTIVE");
        assertThat(a1.get("activatedBy").asText()).isEqualTo(adminAll.getEmployeeCode());
        Long ledgerId = a1.get("openingLedgerEntryId").asLong();
        JsonNode a2 = json.readTree(mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/activate").with(as(adminAll))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(a2.get("openingLedgerEntryId").asLong()).as("retry returns the same posting").isEqualTo(ledgerId);
        assertThat(count("select count(*) from leave_ledger_entries where employee_id = ? and source = 'MIGRATION_OPENING_BALANCE'", subject1.getId())).isEqualTo(1);
        assertThat(ids("/api/leave-reconciliation/report/activated", adminAll)).contains(rec1);

        JsonNode audit = json.readTree(mvc.perform(get("/api/leave-reconciliation/" + rec1 + "/audit").with(as(adminAll))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<String> actions = new ArrayList<>(); for (JsonNode e : audit) actions.add(e.get("action").asText());
        assertThat(actions).containsExactly("PREPARED", "CERTIFIED", "ACTIVATED");
        assertThat(audit.get(1).get("actor").asText()).isEqualTo(adminAll.getEmployeeCode());
    }

    @Test void t24_returnForCorrectionNeedsAReason_andTheVerifyPermission() throws Exception {
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/verify").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY)).andExpect(status().isOk());
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/return").with(as(makerAll)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/return").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/return").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"figures differ from the leave card\"}")).andExpect(status().isOk());
        assertThat(dbStatus(rec1)).isEqualTo("RECONCILIATION_REQUIRED");
    }

    // ---- TEST 25: scope / BOLA ---------------------------------------------------------------------------------------------------------------------

    @Test void t25_scopeDecidesWhichEmployeesARecordBelongsTo_forReadsTransitionsAndLists() throws Exception {
        // OFFICE scope: only the employees of that office
        mvc.perform(get("/api/leave-reconciliation/" + rec1).with(as(adminOffice1))).andExpect(status().isOk());
        for (Long foreign : List.of(rec2, recHo)) {
            mvc.perform(get("/api/leave-reconciliation/" + foreign).with(as(adminOffice1))).andExpect(status().isForbidden());
            mvc.perform(get("/api/leave-reconciliation/" + foreign + "/audit").with(as(adminOffice1))).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/" + foreign + "/verify").with(as(adminOffice1)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY)).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/" + foreign + "/return").with(as(adminOffice1)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-reconciliation/" + foreign + "/activate").with(as(adminOffice1))).andExpect(status().isForbidden());
        }
        assertThat(dbStatus(rec2)).as("nothing happened to the out-of-scope records").isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(ids("/api/leave-reconciliation/awaiting-verification", adminOffice1)).contains(rec1).doesNotContain(rec2, recHo);
        assertThat(ids("/api/leave-reconciliation/report/unreconciled", adminOffice1)).contains(rec1).doesNotContain(rec2, recHo);
        mvc.perform(post("/api/leave-reconciliation/" + rec1 + "/verify").with(as(adminOffice1)).contentType(MediaType.APPLICATION_JSON).content(CERTIFY)).andExpect(status().isOk());

        // HO scope: only head-office employees
        assertThat(ids("/api/leave-reconciliation/awaiting-verification", adminHo)).contains(recHo).doesNotContain(rec1, rec2);
        mvc.perform(get("/api/leave-reconciliation/" + recHo).with(as(adminHo))).andExpect(status().isOk());
        mvc.perform(get("/api/leave-reconciliation/" + rec2).with(as(adminHo))).andExpect(status().isForbidden());

        // ALL_JCI sees everything
        assertThat(ids("/api/leave-reconciliation/awaiting-verification", adminAll)).contains(rec2, recHo);
        mvc.perform(get("/api/leave-reconciliation/" + rec2).with(as(adminAll))).andExpect(status().isOk());

        // SELF covers only the caller's own employee record: no other employee's reconciliation is reachable
        for (Long rec : List.of(rec1, rec2, recHo)) mvc.perform(get("/api/leave-reconciliation/" + rec).with(as(adminSelf))).andExpect(status().isForbidden());
        assertThat(ids("/api/leave-reconciliation/awaiting-verification", adminSelf)).doesNotContain(rec1, rec2, recHo);

        // REGION (V270): adminRegion is posted at ro1 itself, so its region group is {ro1} here (no
        // subordinate offices in this fixture) - same reach as OFFICE, never HO or the other RO.
        // rec1 was already verified above, so it no longer appears in "awaiting-verification" - the
        // direct read is the meaningful assertion here; the list check only needs the negative cases.
        mvc.perform(get("/api/leave-reconciliation/" + rec1).with(as(adminRegion))).andExpect(status().isOk());
        mvc.perform(get("/api/leave-reconciliation/" + rec2).with(as(adminRegion))).andExpect(status().isForbidden());
        mvc.perform(get("/api/leave-reconciliation/" + recHo).with(as(adminRegion))).andExpect(status().isForbidden());
        assertThat(ids("/api/leave-reconciliation/awaiting-verification", adminRegion)).doesNotContain(rec2, recHo);
    }

    @Test void t25_bulkRowsOutsideTheMakersScopeAreRejectedPerRow_previewAndImport() throws Exception {
        Employee inScope = at(regular("QI", Gender.MALE), ro1);
        Employee outScope = regular("QJ", Gender.FEMALE);
        List<Map<String, Object>> rows = List.of(row(inScope.getEmployeeCode(), "EL", "10"), row(outScope.getEmployeeCode(), "EL", "10"), row(inScope.getEmployeeCode(), "HPL", null));

        JsonNode preview = json.readTree(mvc.perform(post("/api/leave-reconciliation/bulk/preview").with(as(makerOffice1)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(rows)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(preview.get("rows").get(0).get("status").asText()).isEqualTo("SUCCESS");
        assertThat(preview.get("rows").get(1).get("status").asText()).isEqualTo("ERROR");
        assertThat(preview.get("rows").get(1).get("message").asText()).contains("scope");
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id in (?, ?)", inScope.getId(), outScope.getId())).as("preview persists nothing").isZero();

        JsonNode imported = json.readTree(mvc.perform(post("/api/leave-reconciliation/bulk/import").with(as(makerOffice1)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(rows)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(imported.get("successCount").asInt()).isEqualTo(2);
        assertThat(imported.get("errorCount").asInt()).isEqualTo(1);
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id = ?", outScope.getId())).as("no record for the out-of-scope employee").isZero();
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id = ? and status = 'RECONCILIATION_REQUIRED' and imported_by_employee_id = ?", inScope.getId(), makerOffice1.getId())).isEqualTo(2);

        // the unknown EL/HPL report shows the HPL row as UNKNOWN (null, never 0) with its provenance, to the maker who can see that employee
        JsonNode unknown = json.readTree(mvc.perform(get("/api/leave-reconciliation/report/unknown-el-hpl").with(as(makerOffice1))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode hplRow = null; for (JsonNode r : unknown) if (r.get("employeeCode").asText().equals(inScope.getEmployeeCode()) && r.get("leaveType").asText().equals("HPL")) hplRow = r;
        assertThat(hplRow).isNotNull();
        assertThat(hplRow.get("unknown").asBoolean()).isTrue();
        assertThat(hplRow.get("openingBalance").isNull()).as("UNKNOWN is null, not 0").isTrue();
        assertThat(hplRow.get("sourceType").asText()).isEqualTo("CERTIFIED_HR_STATEMENT");
        assertThat(hplRow.get("takeOnAsOfDate").asText()).isEqualTo("2026-01-01");
        assertThat(hplRow.get("preparedBy").asText()).isEqualTo(makerOffice1.getEmployeeCode());
    }

    private Map<String, Object> row(String code, String head, String value) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("employeeCode", code); m.put("leaveType", head); m.put("balanceYear", 2026); m.put("balanceValue", value == null ? null : new java.math.BigDecimal(value)); m.put("sourceType", "CERTIFIED_HR_STATEMENT");
        m.put("sourceReference", "HR-2026/" + seq); m.put("sourcePeriod", "2010-2025"); m.put("takeOnAsOfDate", "2026-01-01"); m.put("sourceDocumentRef", "DOC-" + seq);
        return m;
    }

    private String dbStatus(Long id) { return jdbc.queryForObject("select status from leave_balance_reconciliations where id = ?", String.class, id); }
}
