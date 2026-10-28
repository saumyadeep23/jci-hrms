package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.LeavePolicyFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gate B over HTTP with the real SecurityConfig and DB-backed RBAC: permission per action, maker-checker at the API, SYSTEM_ADMIN denial, ALL_JCI scope (OFFICE / HO / SELF / REGION grants
 * never authorise organisation-wide policy governance - hasPermissionAllJci only ever matches an
 * ALL_JCI-scoped grant, regardless of how broad an OFFICE/HO/REGION grant's own resolved office set
 * is - V270), BOLA on proposal references, and the read APIs. Every employee, office and leave type is synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LeavePolicyGovernanceSecurityIT extends LeavePolicyFixture {
    private static final String BASE_URL = "/api/leave-policy-governance";
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository roleAssignments; @Autowired RegionalOfficeRepository offices;
    private final List<Long> grants = new ArrayList<>();
    private Employee user, sysAdmin, sysAdminWithRole, makerAll, adminAll, dual, makerOffice, adminOffice, adminHo, adminRegion, adminSelf;
    private String code, key; private long typeId;

    @BeforeEach void setUp() {
        code = "GS" + seq; key = code + ":REGULAR";
        typeId = jdbc.queryForObject("INSERT INTO leave_types (code, name, annual_quota, is_encashable, is_active) VALUES (?, ?, 0.0, false, true) RETURNING id", Long.class, code, "Gate B security synthetic " + code);
        jdbc.update("INSERT INTO leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (?, 'REGULAR')", typeId);
        jdbc.update("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, min_spell_days, max_spell_days, annual_limit_days, career_limit_days, holiday_treatment, "
                + "accounting_mode, pay_consequence, source_clause) VALUES (?, 'REGULAR', false, 1, DATE '2000-01-01', 'ACTIVE', 1, 5, 30, 300, 'COUNT_ALL', 'NON_DEBIT', 'PAID', 'Gate B synthetic rule')", typeId);
        RegionalOffice ro = offices.save(new RegionalOffice(String.format("%02d", 80 + seq % 19), "Policy RO " + seq, "State", CityClass.X, true));
        RegionalOffice ho = new RegionalOffice(String.format("%02d", 99 - seq % 19), "Policy HO " + seq, "State", CityClass.X, true);
        ho.setOfficeType(OfficeType.HEAD_OFFICE); ho = offices.save(ho);

        user = regular("PU", Gender.MALE); sysAdmin = regular("PS", Gender.FEMALE); sysAdminWithRole = regular("PW", Gender.MALE); makerAll = regular("PM", Gender.MALE); adminAll = regular("PA", Gender.FEMALE);
        dual = regular("PD", Gender.MALE);
        // Office-access scope enforcement (V270): HO/REGION require the grantee's OWN posting to fit
        // (HEAD_OFFICE / a Regional Office respectively) - the exact office doesn't matter for this
        // test's assertions (organisation-wide governance requires ALL_JCI regardless of where any of
        // these are posted), only that the grant can be created at all.
        makerOffice = regular("PO", Gender.FEMALE); adminOffice = regular("PP", Gender.MALE);
        adminHo = at(regular("PH", Gender.FEMALE), ho); adminRegion = at(regular("PR", Gender.MALE), ro); adminSelf = regular("PF", Gender.FEMALE);
        grant(user, "USER", ScopeType.ALL_JCI, null); grant(sysAdmin, "SYSTEM_ADMIN", ScopeType.ALL_JCI, null);
        grant(sysAdminWithRole, "SYSTEM_ADMIN", ScopeType.ALL_JCI, null); grant(sysAdminWithRole, "HR_ADMIN_PERS", ScopeType.ALL_JCI, null);   // technical admin who ALSO holds the explicit HR business role
        grant(makerAll, "HR_MAKER_PERS", ScopeType.ALL_JCI, null); grant(adminAll, "HR_ADMIN_PERS", ScopeType.ALL_JCI, null);
        grant(dual, "HR_MAKER_PERS", ScopeType.ALL_JCI, null); grant(dual, "HR_ADMIN_PERS", ScopeType.ALL_JCI, null);
        grant(makerOffice, "HR_MAKER_PERS", ScopeType.OFFICE, null); grant(adminOffice, "HR_ADMIN_PERS", ScopeType.OFFICE, null);
        grant(adminHo, "HR_ADMIN_PERS", ScopeType.HO, null); grant(adminRegion, "HR_ADMIN_PERS", ScopeType.REGION, null); grant(adminSelf, "HR_ADMIN_PERS", ScopeType.SELF, null);
    }

    @AfterEach void cleanUp() {
        tx.executeWithoutResult(s -> grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "policy governance IT cleanup"); roleAssignments.save(a); } })));
        jdbc.update("UPDATE leave_category_rules SET status = 'RETIRED' WHERE leave_type_id = ?", typeId);
        jdbc.update("UPDATE leave_types SET is_active = false WHERE id = ?", typeId);
    }

    private Employee at(Employee e, RegionalOffice office) { e.setRegionalOffice(office); return employees.save(e); }

    private void grant(Employee e, String role, ScopeType scope, Long scopeValue) {
        ApplicationUser u = users.findByEmployee_Id(e.getId()).orElseGet(() -> users.save(new ApplicationUser(e, "lp-" + seq + "-" + e.getId())));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, scope, scopeValue, null)).getId());
    }

    private RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("lp-" + e.getId()).claim("employee_id", e.getId())).authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private String body(String param, Object value) throws Exception { return body(param, value, "2041-06-03"); }

    private String body(String param, Object value, String effectiveFrom) throws Exception {
        return json.writeValueAsString(Map.of("ruleKey", key, "changes", Map.of(param, value), "effectiveFrom", effectiveFrom, "reason", "Circular revises the limit", "reference", "JCI/HR/CIR/2041/07"));
    }

    private JsonNode call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, Employee as, int expected) throws Exception {
        MvcResult r = mvc.perform(req.with(as(as)).contentType(MediaType.APPLICATION_JSON)).andExpect(status().is(expected)).andReturn();
        String text = r.getResponse().getContentAsString();
        return text.isBlank() ? null : json.readTree(text);
    }

    private String propose(Employee maker) throws Exception {
        return call(post(BASE_URL + "/proposals").content(body("MAX_SPELL_DAYS", 3)), maker, 200).get("proposalRef").asText();
    }

    private String dbStatus(String ref) { return jdbc.queryForObject("SELECT status FROM leave_policy_change_proposals WHERE proposal_ref = ?", String.class, ref); }

    // ---- authentication and permission --------------------------------------------------------------------------------------------------------------

    @Test void unauthenticatedCallersAreRefusedEverywhere() throws Exception {
        mvc.perform(get(BASE_URL + "/catalog")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE_URL + "/rules")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE_URL + "/audit")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE_URL + "/preview").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE_URL + "/proposals/LPC-1/approve")).andExpect(status().isUnauthorized());
    }

    @Test void b04_b07_plainUsersAndSystemAdminHaveNoPolicyAuthority_evenWithAnHrRoleTheyGetOnlyThatRolesPermissions() throws Exception {
        String ref = propose(makerAll);
        for (Employee denied : List.of(user, sysAdmin)) {
            for (String url : List.of("/catalog", "/rules", "/rules/" + key, "/rules/" + key + "/versions", "/rules/" + key + "/versions/1", "/rules/" + key + "/future", "/proposals", "/proposals/" + ref, "/audit"))
                mvc.perform(get(BASE_URL + url).with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(post(BASE_URL + "/preview").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content(body("MAX_SPELL_DAYS", 3))).andExpect(status().isForbidden());
            mvc.perform(post(BASE_URL + "/proposals").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content(body("MAX_SPELL_DAYS", 2))).andExpect(status().isForbidden());
            mvc.perform(post(BASE_URL + "/proposals/" + ref + "/approve").with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(post(BASE_URL + "/proposals/" + ref + "/reject").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"x\"}")).andExpect(status().isForbidden());
        }
        assertThat(dbStatus(ref)).isEqualTo("PROPOSED");
        // the technical role adds nothing: SYSTEM_ADMIN + an explicit HR_ADMIN_PERS assignment may approve ONLY because of the HR role (and still never propose)
        mvc.perform(post(BASE_URL + "/proposals").with(as(sysAdminWithRole)).contentType(MediaType.APPLICATION_JSON).content(body("MAX_SPELL_DAYS", 2))).andExpect(status().isForbidden());
        // permissions are DB rows: no technical role holds any policy permission; the maker cannot approve, the checker cannot propose
        assertThat(count("SELECT count(*) FROM role_permissions WHERE permission_code LIKE 'LEAVE_POLICY_%' AND role_code IN ('SYSTEM_ADMIN','SUPER_ADMIN','USER')")).isZero();
        assertThat(count("SELECT count(*) FROM role_permissions WHERE role_code = 'HR_MAKER_PERS' AND permission_code = 'LEAVE_POLICY_APPROVE'")).isZero();
        assertThat(count("SELECT count(*) FROM role_permissions WHERE role_code = 'HR_ADMIN_PERS' AND permission_code = 'LEAVE_POLICY_PROPOSE'")).isZero();
        assertThat(count("SELECT count(*) FROM role_permissions WHERE role_code = 'HR_MAKER_PERS' AND permission_code IN ('LEAVE_POLICY_VIEW','LEAVE_POLICY_PROPOSE')")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM role_permissions WHERE role_code = 'HR_ADMIN_PERS' AND permission_code IN ('LEAVE_POLICY_VIEW','LEAVE_POLICY_APPROVE')")).isEqualTo(2);
    }

    // ---- maker / checker over the API ---------------------------------------------------------------------------------------------------------------

    @Test void b03_b05_b06_makerProposes_makerCanNotDecide_independentCheckerApproves() throws Exception {
        JsonNode preview = call(post(BASE_URL + "/preview").content(body("MAX_SPELL_DAYS", 3)), makerAll, 200);
        assertThat(preview.get("valid").asBoolean()).isTrue(); assertThat(preview.get("prospective").asBoolean()).isTrue(); assertThat(preview.get("historicalRecalculation").asBoolean()).isFalse();
        assertThat(count("SELECT count(*) FROM leave_policy_change_proposals WHERE leave_type_id = ?", typeId)).as("preview persists nothing").isZero();

        JsonNode proposal = call(post(BASE_URL + "/proposals").content(body("MAX_SPELL_DAYS", 3)), makerAll, 200);
        String ref = proposal.get("proposalRef").asText();
        assertThat(proposal.get("status").asText()).isEqualTo("PROPOSED");
        assertThat(proposal.has("id")).as("no internal database id is exposed").isFalse();
        assertThat(proposal.get("proposedBy").asText()).isEqualTo(makerAll.getEmployeeCode());

        // maker: no approval, no rejection; checker: no proposal, no preview
        mvc.perform(post(BASE_URL + "/proposals/" + ref + "/approve").with(as(makerAll))).andExpect(status().isForbidden());
        mvc.perform(post(BASE_URL + "/proposals/" + ref + "/reject").with(as(makerAll)).contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(post(BASE_URL + "/proposals").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content(body("MAX_SPELL_DAYS", 2))).andExpect(status().isForbidden());
        mvc.perform(post(BASE_URL + "/preview").with(as(adminAll)).contentType(MediaType.APPLICATION_JSON).content(body("MAX_SPELL_DAYS", 2))).andExpect(status().isForbidden());
        assertThat(dbStatus(ref)).isEqualTo("PROPOSED");

        JsonNode done = call(post(BASE_URL + "/proposals/" + ref + "/approve").content("{\"remarks\":\"Verified against the circular\"}"), adminAll, 200);
        assertThat(done.get("status").asText()).isEqualTo("APPROVED"); assertThat(done.get("decidedBy").asText()).isEqualTo(adminAll.getEmployeeCode()); assertThat(done.get("resultingVersion").asInt()).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM leave_category_rules WHERE leave_type_id = ?", typeId)).isEqualTo(2);
        // a technical admin holding an explicit HR_ADMIN_PERS role is an ordinary checker: a second proposal by the maker is decided by them
        String second = call(post(BASE_URL + "/proposals").content(body("MAX_SPELL_DAYS", 2, "2041-07-01")), makerAll, 200).get("proposalRef").asText();
        assertThat(call(post(BASE_URL + "/proposals/" + second + "/reject").content("{\"remarks\":\"Not authorised\"}"), sysAdminWithRole, 200).get("status").asText()).isEqualTo("REJECTED");
    }

    @Test void b05_aUserHoldingBothRolesCanNotApproveTheirOwnProposal() throws Exception {
        String ref = propose(dual);
        mvc.perform(post(BASE_URL + "/proposals/" + ref + "/approve").with(as(dual))).andExpect(status().isForbidden());
        mvc.perform(post(BASE_URL + "/proposals/" + ref + "/reject").with(as(dual)).contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"self\"}")).andExpect(status().isForbidden());
        assertThat(dbStatus(ref)).isEqualTo("PROPOSED");
        assertThat(count("SELECT count(*) FROM leave_category_rules WHERE leave_type_id = ?", typeId)).isEqualTo(1);
        // an independent checker can still decide it
        call(post(BASE_URL + "/proposals/" + ref + "/reject").content("{}"), adminAll, 400);                                        // remarks are mandatory on a rejection
        assertThat(call(post(BASE_URL + "/proposals/" + ref + "/reject").content("{\"remarks\":\"Rejected\"}"), adminAll, 200).get("status").asText()).isEqualTo("REJECTED");
    }

    // ---- scope ------------------------------------------------------------------------------------------------------------------------------------------

    @Test void b24_b25_onlyAnAllJciGrantAuthorisesOrganisationWideGovernance_regionFailsClosed() throws Exception {
        String ref = propose(makerAll);
        for (Employee scoped : List.of(makerOffice, adminOffice, adminHo, adminRegion, adminSelf)) {
            mvc.perform(get(BASE_URL + "/catalog").with(as(scoped))).andExpect(status().isForbidden());
            mvc.perform(get(BASE_URL + "/rules").with(as(scoped))).andExpect(status().isForbidden());
            mvc.perform(get(BASE_URL + "/proposals/" + ref).with(as(scoped))).andExpect(status().isForbidden());
            mvc.perform(get(BASE_URL + "/audit").with(as(scoped))).andExpect(status().isForbidden());
            mvc.perform(post(BASE_URL + "/proposals").with(as(scoped)).contentType(MediaType.APPLICATION_JSON).content(body("MAX_SPELL_DAYS", 2))).andExpect(status().isForbidden());
            mvc.perform(post(BASE_URL + "/proposals/" + ref + "/approve").with(as(scoped))).andExpect(status().isForbidden());
        }
        assertThat(dbStatus(ref)).as("no out-of-scope caller changed anything").isEqualTo("PROPOSED");
        // BOLA: an out-of-scope caller learns nothing about whether a reference exists; an authorised caller gets a clean not-found
        mvc.perform(get(BASE_URL + "/proposals/LPC-9999-999999").with(as(adminOffice))).andExpect(status().isForbidden());
        JsonNode missing = call(get(BASE_URL + "/proposals/LPC-9999-999999"), adminAll, 400);
        assertThat(missing.toString()).contains("PROPOSAL_NOT_FOUND");
    }

    // ---- validation and protected invariants over HTTP ----------------------------------------------------------------------------------------------

    @Test void b02_b17_b19_serverSideValidationRejectsInvariantEditsAndBadValues() throws Exception {
        assertThat(call(post(BASE_URL + "/proposals").content(body("APPEND_ONLY_LEDGER", 0)), makerAll, 400).toString()).contains("CODE_INVARIANT_NOT_EDITABLE");
        assertThat(call(post(BASE_URL + "/proposals").content(body("EL_PERMANENT_CEILING", 400)), makerAll, 400).toString()).contains("PARAMETER_NOT_EDITABLE");
        assertThat(call(post(BASE_URL + "/proposals").content(body("MAX_SPELL_DAYS", -4)), makerAll, 400).toString()).contains("VALUE_NOT_POSITIVE");
        assertThat(call(post(BASE_URL + "/preview").content(body("MAX_SPELL_DAYS", 0)), makerAll, 200).get("valid").asBoolean()).as("preview reports the problem instead of failing").isFalse();
        call(post(BASE_URL + "/proposals").content("{not json"), makerAll, 400);
        assertThat(call(post(BASE_URL + "/preview").content(json.writeValueAsString(Map.of("ruleKey", "CL:MARTIAN", "changes", Map.of("MAX_SPELL_DAYS", 3), "effectiveFrom", "2041-06-03"))), makerAll, 400).toString()).contains("UNSUPPORTED_CATEGORY");
        assertThat(count("SELECT count(*) FROM leave_policy_change_proposals WHERE leave_type_id = ?", typeId)).isZero();
    }

    // ---- B23: current / history / future / version / audit APIs -------------------------------------------------------------------------------------

    @Test void b23_currentHistoryFutureVersionAndAuditApisReturnTheRightVersions() throws Exception {
        JsonNode catalog = call(get(BASE_URL + "/catalog"), makerAll, 200);
        assertThat(catalog.findValuesAsText("category")).contains("GOVERNED_CONFIGURATION", "CODE_INVARIANT", "MASTER_DATA", "DERIVED", "EXTERNAL_INTEGRATION");
        boolean invariantReadOnly = true;
        for (JsonNode e : catalog) if ("CODE_INVARIANT".equals(e.get("category").asText())) invariantReadOnly &= !e.get("editable").asBoolean();
        assertThat(invariantReadOnly).isTrue();

        String ref = propose(makerAll);
        JsonNode open = call(get(BASE_URL + "/proposals").queryParam("status", "PROPOSED").queryParam("ruleKey", key), adminAll, 200);
        assertThat(open).hasSize(1); assertThat(open.get(0).get("proposalRef").asText()).isEqualTo(ref);
        call(post(BASE_URL + "/proposals/" + ref + "/approve").content("{}"), adminAll, 200);

        JsonNode rule = call(get(BASE_URL + "/rules/" + key), makerAll, 200);
        assertThat(rule.get("current").get("version").asInt()).isEqualTo(1); assertThat(rule.get("future")).hasSize(1); assertThat(rule.get("future").get(0).get("version").asInt()).isEqualTo(2);
        assertThat(rule.get("future").get(0).get("lifecycle").asText()).isEqualTo("FUTURE_EFFECTIVE"); assertThat(rule.get("openProposal").asBoolean()).isFalse();
        JsonNode versions = call(get(BASE_URL + "/rules/" + key + "/versions"), makerAll, 200);
        assertThat(versions).hasSize(2); assertThat(versions.get(0).get("effectiveTo").asText()).isEqualTo("2041-06-02");
        JsonNode future = call(get(BASE_URL + "/rules/" + key + "/future"), makerAll, 200);
        assertThat(future).hasSize(1); assertThat(future.get(0).get("effectiveFrom").asText()).isEqualTo("2041-06-03");
        JsonNode v2 = call(get(BASE_URL + "/rules/" + key + "/versions/2"), makerAll, 200);
        assertThat(v2.get("proposalRef").asText()).isEqualTo(ref); assertThat(v2.get("approvedBy").asText()).isEqualTo(adminAll.getEmployeeCode()); assertThat(v2.get("proposedBy").asText()).isEqualTo(makerAll.getEmployeeCode());
        boolean threeDays = false;
        for (JsonNode p : v2.get("parameters")) if ("MAX_SPELL_DAYS".equals(p.get("key").asText())) threeDays = p.get("value").decimalValue().intValue() == 3;
        assertThat(threeDays).isTrue();
        assertThat(rule.has("id")).isFalse(); assertThat(v2.has("id")).isFalse();
        call(get(BASE_URL + "/rules/" + key + "/versions/9"), makerAll, 400);

        JsonNode audit = call(get(BASE_URL + "/audit").queryParam("proposalRef", ref), adminAll, 200);
        assertThat(audit).hasSize(2); assertThat(audit.get(0).get("action").asText()).isEqualTo("PROPOSED"); assertThat(audit.get(1).get("action").asText()).isEqualTo("APPROVED");
        assertThat(audit.get(1).get("decidedBy").asText()).isEqualTo(adminAll.getEmployeeCode());
        assertThat(call(get(BASE_URL + "/rules"), makerAll, 200).findValuesAsText("ruleKey")).contains(key);
    }
}
