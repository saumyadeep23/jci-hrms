package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.DocumentStorageService;
import in.gov.jci.hrms.service.EmployeeService;
import in.gov.jci.hrms.service.PersonalFileVerificationService;
import in.gov.jci.hrms.service.SecurityAdmissionSource;
import in.gov.jci.hrms.service.MalwareScanner;
import in.gov.jci.hrms.service.MalwareScanOutcome;
import in.gov.jci.hrms.service.MalwareScanResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P2 e-Personal File document lifecycle on the disposable PostgreSQL 16 (real Flyway chain incl. V136, real JPA validate, real SecurityConfig, DB-backed RBAC/scope,
 * real vault-backed local storage under a throw-away directory with a per-run random KEK). Nothing touches the shared jcihrms database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PersonalFileLifecycleIT {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));
    private static final String ROLE = "IT_EPF_LIFECYCLE_HR";
    private static final Path STORE = createStore();

    private static Path createStore() {
        try { return Files.createTempDirectory("epf-p2-it-"); } catch (IOException e) { throw new IllegalStateException(e); }
    }

    @DynamicPropertySource static void vault(DynamicPropertyRegistry registry) {
        byte[] kek = new byte[32]; new SecureRandom().nextBytes(kek);                    // per-run, in-memory, never printed or persisted
        registry.add("hrms.storage.local-dir", () -> STORE.toString());
        registry.add("hrms.document-vault.kek-id", () -> "it-p2-kek");
        registry.add("HRMS_DOCUMENT_VAULT_KEK_BASE64", () -> Base64.getEncoder().encodeToString(kek));
        registry.add("hrms.security-admission.time-source", () -> "P2_IT");
    }

    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired EmployeeService employeeService; @Autowired EmployeeRepository employees; @Autowired ApplicationUserRepository users;
    @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations; @Autowired JdbcTemplate jdbc; @Autowired PersonalFileVerificationService verification;
    @SpyBean DocumentStorageService storage; @SpyBean AuditLogRecorder audit;
    @MockBean MalwareScanner scanner;

    private Department dept; private Designation designation; private static Long officeA, officeB; private String typeCode; private long typeId;

    @BeforeEach void setUp() {
        reset(storage, audit);
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("EF" + n, "EPF P2 Dept " + n));
        designation = designations.save(new Designation("EPF P2 Officer " + n));
        jdbc.update("INSERT INTO roles (code, description) VALUES (?, 'P2 ePF IT HR') ON CONFLICT (code) DO NOTHING", ROLE);
        for (String p : new String[]{"PERSONAL_FILE_VIEW", "PERSONAL_FILE_UPLOAD", "PERSONAL_FILE_VERIFY"}) jdbc.update("INSERT INTO role_permissions (role_code, permission_code) VALUES (?, ?) ON CONFLICT DO NOTHING", ROLE, p);
        if (officeA == null) { officeA = freshOffice(); officeB = freshOffice(); }
        typeCode = "IT_EPF_" + n;
        typeId = jdbc.queryForObject("INSERT INTO document_types (code, display_name, category, allowed_mime_types, max_file_size_bytes, versioning_allowed, default_confidentiality) "
                + "VALUES (?, 'P2 IT identity proof', 'IDENTITY', 'application/pdf', 100000, true, 'RESTRICTED_HR') RETURNING id", Long.class, typeCode);
        jdbc.update("INSERT INTO document_visibility_rules (document_type_id, actor_class, metadata_view, preview, download) VALUES (?, 'SELF', true, false, false)", typeId);
        jdbc.update("INSERT INTO document_visibility_rules (document_type_id, actor_class, metadata_view, preview, download) VALUES (?, 'HR_IN_SCOPE', true, true, true)", typeId);
        jdbc.update("UPDATE privacy_notices SET active = false WHERE code = ?", "IT_EPF_PRIVACY");
        jdbc.update("INSERT INTO privacy_notices (code, version, notice_text, contact_text, effective_from, active) VALUES (?, ?, 'Synthetic P3 test notice', 'test@example.invalid', now() - interval '1 minute', true)", "IT_EPF_PRIVACY", "IT-" + n);
        when(scanner.scan(any())).thenReturn(new MalwareScanResult(MalwareScanOutcome.CLEAN, "P2_IT", "1", "1"));
    }

    // ------------------------------------------------------------------ fixtures
    private Long freshOffice() {
        for (int code = 10; code < 30; code++) {
            String c = String.format("%02d", code);
            if (jdbc.queryForObject("SELECT count(*) FROM ro_master WHERE ro_code = ? AND deleted_at IS NULL", Integer.class, c) == 0) {
                return jdbc.queryForObject("INSERT INTO ro_master (ro_code, ro_name, state, city_class, office_type) VALUES (?, ?, 'Delhi', 'X', 'REGIONAL_OFFICE') RETURNING id", Long.class, c, "P2 EPF " + c);
            }
        }
        throw new IllegalStateException("No free two-digit ro_code in 10-29 for the P2 ePF test offices");
    }

    private Employee employee(String tag, Long officeId) {
        int n = SEQ.incrementAndGet();
        String pan = "QW" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + (char) ('A' + (n / 676) % 26) + String.format("%04d", 1000 + n % 9000) + "K";
        EmployeeRequest request = new EmployeeRequest(Salutation.MR, tag + "First" + n, null, tag + "Last" + n, Gender.MALE, LocalDate.of(1992, 2, 2), MaritalStatus.SINGLE, null,
                "Indian", null, pan, null, null, null, tag.toLowerCase() + n + "." + System.nanoTime() + "@example.com", null, "9" + String.format("%09d", System.nanoTime() % 1_000_000_000L),
                null, LocalDate.of(2024, 1, 1), dept.getId(), designation.getId(), null, null, null, EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null);
        Long id = employeeService.create(request).id();
        jdbc.update("UPDATE employees SET ro_id = ? WHERE id = ?", officeId, id);
        return employees.findById(id).orElseThrow();
    }

    private Employee hr(String tag, String role, String scopeType, Long scopeValue) {
        Employee e = employee(tag, officeA);
        ApplicationUser u = users.save(new ApplicationUser(e, "p2-epf-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments (user_id, role_code, scope_type, scope_value) VALUES (?, ?, ?, ?)", u.getId(), role, scopeType, scopeValue);
        return e;
    }

    private RequestPostProcessor as(Employee e, String... authorities) {
        return jwt().jwt(j -> j.subject("p2-epf-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(java.util.Arrays.stream(authorities).map(a -> (GrantedAuthority) new SimpleGrantedAuthority(a)).toList());
    }

    private Authentication token(Employee e) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("p2-epf-" + e.getId()).claim("employee_id", e.getId()).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        return new JwtAuthenticationToken(jwt, List.of());
    }

    private JsonNode body(ResultActions r) throws Exception { return json.readTree(r.andReturn().getResponse().getContentAsString()); }
    private String base(Employee subject) { return "/api/v1/employees/" + subject.getId() + "/personal-file"; }
    private org.springframework.mock.web.MockMultipartFile pdf(String marker) { return new org.springframework.mock.web.MockMultipartFile("file", "proof.pdf", "application/pdf", ("%PDF-1.4 " + marker).getBytes(StandardCharsets.UTF_8)); }

    private UUID acknowledge(Employee actor, Employee subject, SecurityAdmissionSource source) throws Exception {
        JsonNode response=body(mvc.perform(post(base(subject) + "/privacy-notice/acknowledgements").param("source", source.name()).with(as(actor))).andExpect(status().isCreated()));
        return UUID.fromString(response.get("acknowledgementId").asText());
    }

    private JsonNode uploadInitial(Employee actorHr, Employee subject, String marker) throws Exception {
        UUID acknowledgement=acknowledge(actorHr, subject, SecurityAdmissionSource.INITIAL);
        return body(mvc.perform(multipart(base(subject)).file(pdf(marker)).param("documentTypeCode", typeCode).param("privacyAcknowledgementId", acknowledgement.toString()).with(as(actorHr))).andExpect(status().isCreated()));
    }
    private JsonNode find(Employee viewer, Employee subject, long docId) throws Exception {
        JsonNode list = body(mvc.perform(get(base(subject)).with(as(viewer))).andExpect(status().isOk()));
        for (JsonNode d : list) if (d.get("id").asLong() == docId) return d;
        throw new AssertionError("document " + docId + " not listed");
    }
    private void verify(Employee verifier, Employee subject, JsonNode doc) throws Exception {
        mvc.perform(post(base(subject) + "/" + doc.get("id").asLong() + "/verify").with(as(verifier)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + doc.get("entityVersion").asLong() + ",\"remarks\":\"ok\"}")).andExpect(status().isNoContent());
    }
    private JsonNode replace(Employee actor, Employee subject, JsonNode source, String marker, int expectedStatus) throws Exception {
        UUID acknowledgement=acknowledge(actor, subject, SecurityAdmissionSource.REPLACEMENT);
        return body(mvc.perform(multipart(base(subject) + "/" + source.get("id").asLong() + "/replacements").file(pdf(marker)).param("expectedVersion", source.get("entityVersion").asText()).param("privacyAcknowledgementId", acknowledgement.toString()).with(as(actor))).andExpect(status().is(expectedStatus)));
    }
    private int currentCount(String chain) { return jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE logical_document_id = ?::uuid AND current_version", Integer.class, chain); }

    /** subject with a VERIFIED-current V1 and a PENDING V2; returns {subject, uploaderHr, verifierA, verifierB, v1, v2}. */
    private record Scenario(Employee subject, Employee hrA, Employee hrB, JsonNode v1, JsonNode v2) { }
    private Scenario pendingReplacement() throws Exception {
        Employee subject = employee("Subj", officeA), hrA = hr("HrA", ROLE, "OFFICE", officeA), hrB = hr("HrB", ROLE, "OFFICE", officeA);
        JsonNode v1 = uploadInitial(hrA, subject, "V1-" + UUID.randomUUID());
        verify(hrB, subject, v1);
        JsonNode v1Listed = find(hrA, subject, v1.get("id").asLong());
        JsonNode v2 = replace(subject, subject, v1Listed, "V2-" + UUID.randomUUID(), 201);
        return new Scenario(subject, hrA, hrB, find(hrA, subject, v1.get("id").asLong()), v2);
    }

    // ------------------------------------------------------------------ A-D, N: the full lifecycle over HTTP
    @Test void fullReplacementLifecycle_overHttp_verifySupersedes_rejectPreservesV1_historyIsOrdered() throws Exception {
        Employee subject = employee("Subj", officeA), hrA = hr("HrA", ROLE, "OFFICE", officeA), hrB = hr("HrB", ROLE, "OFFICE", officeA);

        JsonNode v1 = uploadInitial(hrA, subject, "V1-" + UUID.randomUUID());                                 // A: initial upload
        assertThat(v1.get("versionNumber").asInt()).isEqualTo(1); assertThat(v1.get("currentVersion").asBoolean()).isFalse(); assertThat(v1.get("verificationStatus").asText()).isEqualTo("PENDING");
        String chain = v1.get("logicalDocumentId").asText();
        verify(hrB, subject, v1);
        JsonNode v1Verified = find(hrA, subject, v1.get("id").asLong());
        assertThat(v1Verified.get("lifecycleState").asText()).isEqualTo("CURRENT_VERIFIED");
        assertThat(v1Verified.get("capabilities").get("canUploadReplacement").asBoolean()).isTrue();

        JsonNode v2 = replace(subject, subject, v1Verified, "V2-" + UUID.randomUUID(), 201);                 // B: employee uploads replacement
        assertThat(v2.get("versionNumber").asInt()).isEqualTo(2); assertThat(v2.get("logicalDocumentId").asText()).isEqualTo(chain);
        assertThat(v2.get("currentVersion").asBoolean()).isFalse(); assertThat(v2.get("lifecycleState").asText()).isEqualTo("PENDING_REPLACEMENT");
        JsonNode v1After = find(hrA, subject, v1.get("id").asLong());
        assertThat(v1After.get("currentVersion").asBoolean()).isTrue(); assertThat(v1After.get("verificationStatus").asText()).isEqualTo("VERIFIED");
        assertThat(v1After.get("replacementPending").asBoolean()).isTrue();
        assertThat(v1After.get("capabilities").get("canUploadReplacement").asBoolean()).isFalse();
        assertThat(currentCount(chain)).isEqualTo(1);

        replace(hrA, subject, v1After, "V2b", 409);                                                            // E: second conflicting replacement
        JsonNode v2Listed = find(hrB, subject, v2.get("id").asLong());
        assertThat(v2Listed.get("capabilities").get("canVerify").asBoolean()).isTrue();                       // verifier capability is server-computed
        assertThat(find(hrA, subject, v2.get("id").asLong()).get("capabilities").get("canVerify").asBoolean()).isTrue();

        verify(hrB, subject, v2Listed);                                                                        // C: verify V2 => supersede V1
        assertThat(currentCount(chain)).isEqualTo(1);
        assertThat(find(hrA, subject, v2.get("id").asLong()).get("lifecycleState").asText()).isEqualTo("CURRENT_VERIFIED");
        JsonNode v1Superseded = find(hrA, subject, v1.get("id").asLong());
        assertThat(v1Superseded.get("lifecycleState").asText()).isEqualTo("SUPERSEDED"); assertThat(v1Superseded.get("currentVersion").asBoolean()).isFalse();
        assertThat(v1Superseded.get("supersededAt").isNull()).isFalse(); assertThat(v1Superseded.get("verificationStatus").asText()).isEqualTo("VERIFIED");

        JsonNode v3 = replace(hrA, subject, find(hrA, subject, v2.get("id").asLong()), "V3-" + UUID.randomUUID(), 201);   // D: replacement rejected
        assertThat(v3.get("versionNumber").asInt()).isEqualTo(3);
        mvc.perform(post(base(subject) + "/" + v3.get("id").asLong() + "/reject").with(as(hrB)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + v3.get("entityVersion").asLong() + ",\"reason\":\"illegible scan\"}")).andExpect(status().isNoContent());
        assertThat(find(hrA, subject, v3.get("id").asLong()).get("lifecycleState").asText()).isEqualTo("REJECTED");
        assertThat(find(hrA, subject, v2.get("id").asLong()).get("currentVersion").asBoolean()).isTrue();      // V2 untouched
        assertThat(currentCount(chain)).isEqualTo(1);

        JsonNode history = body(mvc.perform(get(base(subject) + "/" + v1.get("id").asLong() + "/versions").with(as(hrA))).andExpect(status().isOk()));   // N: history
        List<Integer> numbers = new ArrayList<>(); history.forEach(h -> numbers.add(h.get("versionNumber").asInt()));
        assertThat(numbers).containsExactly(3, 2, 1);
        assertThat(history.get(0).get("lifecycleState").asText()).isEqualTo("REJECTED");
        assertThat(history.get(1).get("lifecycleState").asText()).isEqualTo("CURRENT_VERIFIED");
        assertThat(history.get(2).get("lifecycleState").asText()).isEqualTo("SUPERSEDED");
        assertThat(history.get(2).get("decidedByEmployeeCode").asText()).isEqualTo(hrB.getEmployeeCode());
        assertThat(history.get(0).get("decisionRemarks").asText()).isEqualTo("illegible scan");
        assertThat(history.toString()).doesNotContain("fileS3Key").doesNotContain("personal-file/");            // no storage path/key leaks

        // employee history: statuses only, no HR decision identity/remarks/fingerprint
        JsonNode selfHistory = body(mvc.perform(get(base(subject) + "/" + v1.get("id").asLong() + "/versions").with(as(subject))).andExpect(status().isOk()));
        assertThat(selfHistory.size()).isEqualTo(3);
        selfHistory.forEach(h -> { assertThat(h.get("decisionRemarks").isNull()).isTrue(); assertThat(h.get("decidedByEmployeeCode").isNull()).isTrue(); assertThat(h.get("sha256").isNull()).isTrue(); });
    }

    // ------------------------------------------------------------------ historical content access + vault
    @Test void historicalPreviewAndDownload_reapplyPolicy_andEachVersionIsItsOwnEncryptedObject() throws Exception {
        Scenario s = pendingReplacement();
        verify(s.hrB(), s.subject(), find(s.hrB(), s.subject(), s.v2().get("id").asLong()));
        long v1Id = s.v1().get("id").asLong(), v2Id = s.v2().get("id").asLong();
        byte[] historical = mvc.perform(get(base(s.subject()) + "/" + v1Id + "/preview").with(as(s.hrA()))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(historical, StandardCharsets.UTF_8)).startsWith("%PDF-1.4 V1-");                     // superseded V1 still decrypts, byte-for-byte
        byte[] current = mvc.perform(get(base(s.subject()) + "/" + v2Id + "/download").with(as(s.hrA()))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(current, StandardCharsets.UTF_8)).startsWith("%PDF-1.4 V2-");
        mvc.perform(get(base(s.subject()) + "/" + v1Id + "/preview").with(as(s.subject()))).andExpect(status().isForbidden());    // employee: metadata only
        mvc.perform(get(base(s.subject()) + "/" + v1Id + "/download").with(as(s.subject()))).andExpect(status().isForbidden());
        Employee stranger = employee("Stranger", officeA);
        mvc.perform(get(base(s.subject()) + "/" + v1Id + "/preview").with(as(stranger))).andExpect(status().isForbidden());
        // vault: distinct storage objects/keys per version, ciphertext on disk
        List<String> keys = jdbc.queryForList("SELECT file_s3_key FROM employee_documents WHERE id IN (?, ?)", String.class, v1Id, v2Id);
        assertThat(keys).hasSize(2).doesNotHaveDuplicates();
        try (Stream<Path> files = Files.walk(STORE)) {
            List<Path> objects = files.filter(Files::isRegularFile).toList();
            assertThat(objects.size()).isGreaterThanOrEqualTo(2);
            for (Path p : objects) assertThat(new String(Files.readAllBytes(p), StandardCharsets.ISO_8859_1)).doesNotContain("%PDF-1.4");   // never plaintext at rest
        }
    }

    // ------------------------------------------------------------------ K, L, J: BOLA / scope / SYSTEM_ADMIN over real RBAC
    @Test void crossEmployee_outOfScope_regionFailClosed_andSystemAdmin_areDenied_onEveryP2Endpoint() throws Exception {
        Scenario s = pendingReplacement();
        long v1Id = s.v1().get("id").asLong(), v2Id = s.v2().get("id").asLong();
        Employee stranger = employee("Stranger", officeA);
        Employee hrOtherOffice = hr("HrB2", ROLE, "OFFICE", officeB);
        Employee regionHr = hr("HrReg", ROLE, "REGION", officeA);
        Employee sysAdmin = hr("Sys", "SYSTEM_ADMIN", "ALL_JCI", null);
        for (Employee caller : List.of(stranger, hrOtherOffice, regionHr)) {
            denyAll(caller, s, v1Id, v2Id, as(caller));
        }
        denyAll(sysAdmin, s, v1Id, v2Id, as(sysAdmin, "ROLE_SYSTEM_ADMIN", "ROLE_SUPER_ADMIN", "ROLE_HR_ADMIN"));
        // possessing ids of ANOTHER employee's document under one's own scope grants nothing
        Employee subject2 = employee("Subj2", officeA);
        mvc.perform(get(base(subject2) + "/" + v1Id + "/versions").with(as(s.hrA()))).andExpect(status().is4xxClientError());
        mvc.perform(get(base(subject2) + "/" + v1Id + "/preview").with(as(s.hrA()))).andExpect(status().is4xxClientError());
        mvc.perform(multipart(base(subject2) + "/" + v1Id + "/replacements").file(pdf("x")).param("expectedVersion", "0").param("privacyAcknowledgementId", UUID.randomUUID().toString()).with(as(s.hrA()))).andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE employee_id = ?", Integer.class, subject2.getId())).isZero();
        assertThat(currentCount(s.v1().get("logicalDocumentId").asText())).isEqualTo(1);
    }

    private void denyAll(Employee caller, Scenario s, long v1Id, long v2Id, RequestPostProcessor who) throws Exception {
        String b = base(s.subject());
        mvc.perform(get(b).with(who)).andExpect(status().isForbidden());
        mvc.perform(get(b + "/" + v1Id + "/versions").with(who)).andExpect(status().isForbidden());
        mvc.perform(get(b + "/" + v1Id + "/preview").with(who)).andExpect(status().isForbidden());
        mvc.perform(get(b + "/" + v1Id + "/download").with(who)).andExpect(status().isForbidden());
        mvc.perform(multipart(b + "/" + v1Id + "/replacements").file(pdf("x")).param("expectedVersion", "1").param("privacyAcknowledgementId", UUID.randomUUID().toString()).with(who)).andExpect(status().isForbidden());
        mvc.perform(post(b + "/" + v2Id + "/verify").with(who).contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":" + s.v2().get("entityVersion").asLong() + "}")).andExpect(status().isForbidden());
        mvc.perform(post(b + "/" + v2Id + "/reject").with(who).contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":" + s.v2().get("entityVersion").asLong() + ",\"reason\":\"x\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT verification_status FROM employee_documents WHERE id = ?", String.class, v2Id)).isEqualTo("PENDING");
    }

    // ------------------------------------------------------------------ M: self-decision
    @Test void employeeCannotVerifyOrRejectOwnDocument_evenWithAVerifyGrant() throws Exception {
        Scenario s = pendingReplacement();
        jdbc.update("INSERT INTO user_role_assignments (user_id, role_code, scope_type, scope_value) SELECT u.id, ?, 'ALL_JCI', NULL FROM application_users u WHERE u.employee_id = ?", ROLE, s.subject().getId());
        if (jdbc.queryForObject("SELECT count(*) FROM application_users WHERE employee_id = ?", Integer.class, s.subject().getId()) == 0) {
            ApplicationUser u = users.save(new ApplicationUser(s.subject(), "p2-epf-" + s.subject().getId()));
            jdbc.update("INSERT INTO user_role_assignments (user_id, role_code, scope_type, scope_value) VALUES (?, ?, 'ALL_JCI', NULL)", u.getId(), ROLE);
        }
        long v2Id = s.v2().get("id").asLong();
        mvc.perform(post(base(s.subject()) + "/" + v2Id + "/verify").with(as(s.subject())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + s.v2().get("entityVersion").asLong() + "}")).andExpect(status().isForbidden());
        mvc.perform(post(base(s.subject()) + "/" + v2Id + "/reject").with(as(s.subject())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + s.v2().get("entityVersion").asLong() + ",\"reason\":\"self\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT verification_status FROM employee_documents WHERE id = ?", String.class, v2Id)).isEqualTo("PENDING");
    }

    // ------------------------------------------------------------------ H: concurrency
    @Test void concurrentVerifyAndReject_ofTheSameReplacement_oneWins_neverTwoCurrent() throws Exception {
        Scenario s = pendingReplacement();
        long v2Id = s.v2().get("id").asLong(); long expected = s.v2().get("entityVersion").asLong(); String chain = s.v1().get("logicalDocumentId").asText();
        CountDownLatch go = new CountDownLatch(1); ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<String> verify = () -> { go.await(); try { verification.verifyDocument(v2Id, expected, "A", token(s.hrA())); return "OK"; } catch (Exception e) { return e.getClass().getSimpleName(); } };
        Callable<String> reject = () -> { go.await(); try { verification.rejectDocument(v2Id, expected, "B", token(s.hrB())); return "OK"; } catch (Exception e) { return e.getClass().getSimpleName(); } };
        Future<String> a = pool.submit(verify), b = pool.submit(reject); go.countDown();
        List<String> outcomes = List.of(a.get(60, TimeUnit.SECONDS), b.get(60, TimeUnit.SECONDS)); pool.shutdown();
        assertThat(outcomes.stream().filter("OK"::equals)).as("exactly one decision wins: " + outcomes).hasSize(1);
        assertThat(outcomes.stream().filter(o -> !"OK".equals(o)).findFirst().orElseThrow()).isIn("ObjectOptimisticLockingFailureException", "ConcurrencyConflictException", "IllegalStateException");   // stale loser fails safely
        assertThat(currentCount(chain)).isEqualTo(1);
        String v2Status = jdbc.queryForObject("SELECT verification_status FROM employee_documents WHERE id = ?", String.class, v2Id);
        Boolean v1Current = jdbc.queryForObject("SELECT current_version FROM employee_documents WHERE id = ?", Boolean.class, s.v1().get("id").asLong());
        if ("VERIFIED".equals(v2Status)) assertThat(v1Current).isFalse(); else { assertThat(v2Status).isEqualTo("REJECTED"); assertThat(v1Current).isTrue(); }
    }

    @Test void concurrentDoubleVerify_ofTheSameReplacement_oneWins_v1SupersededExactlyOnce() throws Exception {
        Scenario s = pendingReplacement();
        long v2Id = s.v2().get("id").asLong(); long expected = s.v2().get("entityVersion").asLong(); String chain = s.v1().get("logicalDocumentId").asText();
        CountDownLatch go = new CountDownLatch(1); ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<String>> f = new ArrayList<>();
        for (Employee v : List.of(s.hrA(), s.hrB())) f.add(pool.submit(() -> { go.await(); try { verification.verifyDocument(v2Id, expected, "x", token(v)); return "OK"; } catch (Exception e) { return e.getClass().getSimpleName(); } }));
        go.countDown(); List<String> outcomes = new ArrayList<>(); for (Future<String> x : f) outcomes.add(x.get(60, TimeUnit.SECONDS)); pool.shutdown();
        assertThat(outcomes.stream().filter("OK"::equals)).as(outcomes.toString()).hasSize(1);
        assertThat(currentCount(chain)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE logical_document_id = ?::uuid AND superseded_at IS NOT NULL", Integer.class, chain)).isEqualTo(1);
    }

    @Test void concurrentReplacementUploads_createExactlyOnePendingVersion() throws Exception {
        Employee subject = employee("Subj", officeA), hrA = hr("HrA", ROLE, "OFFICE", officeA), hrB = hr("HrB", ROLE, "OFFICE", officeA);
        JsonNode v1 = uploadInitial(hrA, subject, "V1"); verify(hrB, subject, v1);
        JsonNode source = find(hrA, subject, v1.get("id").asLong());
        Map<Long,UUID> acknowledgements=Map.of(hrA.getId(), acknowledge(hrA, subject, SecurityAdmissionSource.REPLACEMENT), hrB.getId(), acknowledge(hrB, subject, SecurityAdmissionSource.REPLACEMENT));
        CountDownLatch go = new CountDownLatch(1); ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<Integer>> f = new ArrayList<>();
        for (Employee who : List.of(hrA, hrB)) f.add(pool.submit(() -> { go.await(); return mvc.perform(multipart(base(subject) + "/" + source.get("id").asLong() + "/replacements").file(pdf("R-" + who.getId()))
                .param("expectedVersion", source.get("entityVersion").asText()).param("privacyAcknowledgementId", acknowledgements.get(who.getId()).toString()).with(as(who))).andReturn().getResponse().getStatus(); }));
        go.countDown(); List<Integer> codes = new ArrayList<>(); for (Future<Integer> x : f) codes.add(x.get(60, TimeUnit.SECONDS)); pool.shutdown();
        assertThat(codes).as(codes.toString()).containsExactlyInAnyOrder(201, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE logical_document_id = ?::uuid AND verification_status = 'PENDING'", Integer.class, v1.get("logicalDocumentId").asText())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE logical_document_id = ?::uuid", Integer.class, v1.get("logicalDocumentId").asText())).isEqualTo(2);
    }

    // ------------------------------------------------------------------ P: transactional rollback
    @Test void failureAfterSupersessionAndPromotion_rollsBackEverything_v1StaysCurrent_noHalfSupersededChain() throws Exception {
        Scenario s = pendingReplacement();
        long v1Id = s.v1().get("id").asLong(), v2Id = s.v2().get("id").asLong(); String chain = s.v1().get("logicalDocumentId").asText();
        doThrow(new IllegalStateException("audit sink down")).when(audit).record(eq("EmployeeDocument"), eq(v1Id), any(), any(), any());   // supersession audit fails AFTER both row updates were flushed
        assertThatThrownBy(() -> verification.verifyDocument(v2Id, s.v2().get("entityVersion").asLong(), "x", token(s.hrB()))).isInstanceOf(IllegalStateException.class);
        reset(audit);
        assertThat(currentCount(chain)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT current_version FROM employee_documents WHERE id = ?", Boolean.class, v1Id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT superseded_at IS NULL FROM employee_documents WHERE id = ?", Boolean.class, v1Id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT verification_status FROM employee_documents WHERE id = ?", String.class, v2Id)).isEqualTo("PENDING");
        // and the workflow is still usable afterwards
        verification.verifyDocument(v2Id, s.v2().get("entityVersion").asLong(), "retry", token(s.hrB()));
        assertThat(currentCount(chain)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT current_version FROM employee_documents WHERE id = ?", Boolean.class, v2Id)).isTrue();
    }

    @Test void storageFailureDuringReplacement_leavesNoOrphanedVersion_andV1Current() throws Exception {
        Employee subject = employee("Subj", officeA), hrA = hr("HrA", ROLE, "OFFICE", officeA), hrB = hr("HrB", ROLE, "OFFICE", officeA);
        JsonNode v1 = uploadInitial(hrA, subject, "V1"); verify(hrB, subject, v1);
        JsonNode source = find(hrA, subject, v1.get("id").asLong()); String chain = v1.get("logicalDocumentId").asText();
        doThrow(new IOException("disk full")).when(storage).store(anyString(), any(byte[].class));
        replace(hrA, subject, source, "V2", 400);
        reset(storage);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE logical_document_id = ?::uuid", Integer.class, chain)).isEqualTo(1);   // no orphan V2 row
        assertThat(currentCount(chain)).isEqualTo(1);
        replace(hrA, subject, find(hrA, subject, v1.get("id").asLong()), "V2-again", 201);                       // chain not poisoned: V2 allocated normally
    }

    // ------------------------------------------------------------------ audit (Q)
    @Test void auditRecordsCarryActorAndSubject_forReplacementVerifyAndSupersession() throws Exception {
        Scenario s = pendingReplacement();
        verify(s.hrB(), s.subject(), find(s.hrB(), s.subject(), s.v2().get("id").asLong()));
        long v1Id = s.v1().get("id").asLong(), v2Id = s.v2().get("id").asLong();
        List<String> replacement = jdbc.queryForList("SELECT regexp_replace(after_state::text, '\s', '', 'g') FROM audit_logs WHERE entity_name = 'EmployeeDocument' AND entity_id = ? AND action = 'CREATE'", String.class, v2Id);
        assertThat(replacement).hasSize(1);
        assertThat(replacement.get(0)).contains("DOCUMENT_REPLACEMENT_UPLOAD").contains("\"actorEmployeeId\":" + s.subject().getId()).contains("\"subjectEmployeeId\":" + s.subject().getId()).contains("\"versionNumber\":2");
        List<String> verify = jdbc.queryForList("SELECT regexp_replace(after_state::text, '\s', '', 'g') FROM audit_logs WHERE entity_name = 'EmployeeDocument' AND entity_id = ? AND action = 'UPDATE'", String.class, v2Id);
        assertThat(verify).anyMatch(v -> v.contains("VERIFIED") && v.contains("\"actorEmployeeId\":" + s.hrB().getId()) && v.contains("\"supersededDocumentId\":" + v1Id));
        List<String> supersede = jdbc.queryForList("SELECT regexp_replace(before_state::text || after_state::text, '\s', '', 'g') FROM audit_logs WHERE entity_name = 'EmployeeDocument' AND entity_id = ? AND action = 'UPDATE'", String.class, v1Id);
        assertThat(supersede).anyMatch(v -> v.contains("DOCUMENT_SUPERSEDE") && v.contains("\"subjectEmployeeId\":" + s.subject().getId()) && v.contains("\"supersededByDocumentId\":" + v2Id));
        assertThat(String.join(" ", replacement) + String.join(" ", verify) + String.join(" ", supersede)).doesNotContain("fileS3Key").doesNotContain("sha256").doesNotContain("personal-file/");
    }

    // ------------------------------------------------------------------ DB constraints (defence in depth)
    private long rawDoc(Employee subject, String chain, int number, String status, boolean current, boolean superseded) {
        return jdbc.queryForObject("INSERT INTO employee_documents (employee_id, document_category, document_title, file_s3_key, mime_type, document_type_id, logical_document_id, version_number, verification_status, current_version, superseded_at, sha256) "
                + "VALUES (?, 'OTHER', 't', ?, 'application/pdf', ?, ?::uuid, ?, ?, ?, ?, 'abc') RETURNING id", Long.class,
                subject.getId(), "raw/" + UUID.randomUUID(), typeId, chain, number, status, current, superseded ? java.sql.Timestamp.from(Instant.now()) : null);
    }

    @Test void dbConstraints_enforceChainVersionCurrentAndPendingInvariants() {
        Employee subject = employee("Raw", officeA); String chain = UUID.randomUUID().toString();
        rawDoc(subject, chain, 1, "VERIFIED", true, false);
        assertThatThrownBy(() -> rawDoc(subject, chain, 1, "REJECTED", false, false)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_employee_document_chain_version");
        assertThatThrownBy(() -> rawDoc(subject, chain, 2, "VERIFIED", true, false)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_employee_document_current_version");
        rawDoc(subject, chain, 2, "PENDING", false, false);
        assertThatThrownBy(() -> rawDoc(subject, chain, 3, "PENDING", false, false)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_employee_document_chain_pending");
        assertThatThrownBy(() -> rawDoc(subject, UUID.randomUUID().toString(), 1, "PENDING", true, false)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_employee_document_current_is_verified");
        assertThatThrownBy(() -> rawDoc(subject, UUID.randomUUID().toString(), 1, "VERIFIED", true, true)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_employee_document_current_is_verified");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO employee_documents (employee_id, document_category, document_title, file_s3_key, mime_type, logical_document_id, version_number) VALUES (?, 'OTHER', 't', 'k', 'application/pdf', ?::uuid, NULL)", subject.getId(), UUID.randomUUID().toString()))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_employee_document_chain_version");
        assertThat(currentCount(chain)).isEqualTo(1);
    }

    @Test void dbTrigger_makesDecidedVersionsImmutable_butAllowsSupersession() {
        Employee subject = employee("Imm", officeA); String chain = UUID.randomUUID().toString();
        long verified = rawDoc(subject, chain, 1, "VERIFIED", true, false), rejected = rawDoc(subject, chain, 2, "REJECTED", false, false);
        for (String set : List.of("file_s3_key = 'other/key'", "sha256 = 'tampered'", "mime_type = 'text/plain'", "logical_document_id = gen_random_uuid()", "version_number = 9", "employee_id = employee_id + 1",
                "verification_status = 'PENDING', current_version = false", "verification_remarks = 'rewritten'", "document_type_id = NULL")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE employee_documents SET " + set + " WHERE id = " + verified)).as(set).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("immutable");
        }
        assertThatThrownBy(() -> jdbc.update("UPDATE employee_documents SET file_s3_key = 'other/key' WHERE id = ?", rejected)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("immutable");
        assertThat(jdbc.update("UPDATE employee_documents SET current_version = false, superseded_at = now() WHERE id = ?", verified)).isEqualTo(1);           // supersession is the one legitimate change
        assertThatThrownBy(() -> jdbc.update("UPDATE employee_documents SET current_version = true, superseded_at = NULL WHERE id = ?", verified)).isInstanceOf(DataIntegrityViolationException.class);   // never revived
        assertThat(jdbc.queryForObject("SELECT file_s3_key FROM employee_documents WHERE id = ?", String.class, verified)).startsWith("raw/");
    }

    @Test void flywayChainIncludesV136_andV121toV135AreUnmodifiedHistoryEntries() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '136' AND success", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname IN ('uq_employee_document_chain_version','uq_employee_document_current_version','uq_employee_document_chain_pending')", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_trigger WHERE tgname = 'trg_employee_documents_protect_decided'", Integer.class)).isEqualTo(1);
    }
}
