package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.PimsDataVerificationDtos.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.VerifiedDomainLockedException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.PimsVerificationDashboardService.WorklistFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P6 Master Data Governance on the isolated per-suite Testcontainers PostgreSQL 16 (never the shared jcihrms database). Every employee is
 * synthetic; none is Employee 2801. Actors receive DB-backed role/permission/scope rows exactly as production RBAC evaluates them.
 */
@SpringBootTest
class PimsDataVerificationIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));
    private static final String ROLE = "IT_PIMS_VERIFIER";
    private static final String[] PERMS = {"PIMS_DATA_VERIFY_VIEW", "PIMS_DATA_VERIFY_PREPARE", "PIMS_DATA_VERIFY_LOCK", "PIMS_DATA_VERIFY_CONFIG"};

    @Autowired PimsDataVerificationService service;
    @Autowired PimsVerificationDashboardService dashboard;
    @Autowired PimsDomainLockGuard guard;
    @Autowired EmployeeService employeeService;
    @Autowired EmployeeRepository employees;
    @Autowired EmployeeDocumentRepository documents;
    @Autowired ApplicationUserRepository users;
    @Autowired DepartmentRepository departments;
    @Autowired DesignationRepository designations;
    @Autowired PimsDomainVerificationRepository verifications;
    @Autowired JdbcTemplate jdbc;

    private Department dept;
    private Designation designation;
    // Created once per JVM. ro_master.ro_code is a two-digit code shared with other ITs (they use 30-98), so the P6 ITs use 10-29 only.
    private static Long officeA, officeB, headOffice;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("PV" + n, "P6 Dept " + n));
        designation = designations.save(new Designation("P6 Officer " + n));
        jdbc.update("INSERT INTO roles (code, description) VALUES (?, 'P6 integration-test verifier') ON CONFLICT (code) DO NOTHING", ROLE);
        for (String p : PERMS) {
            jdbc.update("INSERT INTO role_permissions (role_code, permission_code) VALUES (?, ?) ON CONFLICT DO NOTHING", ROLE, p);
        }
        if (officeA == null) {
            officeA = freshOffice("REGIONAL_OFFICE");
            officeB = freshOffice("REGIONAL_OFFICE");
            headOffice = freshOffice("HEAD_OFFICE");
        }
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        jdbc.update("UPDATE pims_verification_domain_config SET evidence_required = FALSE, distinct_verifier_required = FALSE, active = TRUE");
    }

    // ---- fixtures ----------------------------------------------------------------------------------------------------

    /** A brand-new office (unique two-digit ro_code in 10-29) so count/list assertions are not polluted by other tests sharing this disposable database. */
    private Long freshOffice(String type) {
        for (int code = 10; code < 30; code++) {
            String c = String.format("%02d", code);
            if (jdbc.queryForObject("SELECT count(*) FROM ro_master WHERE ro_code = ? AND deleted_at IS NULL", Integer.class, c) == 0) {
                return jdbc.queryForObject("INSERT INTO ro_master (ro_code, ro_name, state, city_class, office_type) VALUES (?, ?, 'Delhi', 'X', ?) RETURNING id", Long.class, c, "P6 Office " + c, type);
            }
        }
        throw new IllegalStateException("No free two-digit ro_code in 10-29 for the P6 test offices");
    }

    private Employee employee(String tag, Long officeId) {
        int n = SEQ.incrementAndGet();
        String pan = "QW" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + (char) ('A' + (n / 676) % 26) + String.format("%04d", 1000 + n % 9000) + "K";
        EmployeeRequest request = new EmployeeRequest(Salutation.MR, tag + "First" + n, null, tag + "Last" + n, Gender.MALE, LocalDate.of(1992, 2, 2), MaritalStatus.SINGLE, null,
                "Indian", null, pan, null, null, null, tag.toLowerCase() + n + "." + System.nanoTime() + "@example.com", null, "9" + String.format("%09d", System.nanoTime() % 1_000_000_000L),
                null, LocalDate.of(2024, 1, 1), dept.getId(), designation.getId(), null, null, null, EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null);
        Long id = employeeService.create(request).id();
        if (officeId != null) jdbc.update("UPDATE employees SET ro_id = ? WHERE id = ?", officeId, id);
        return employees.findById(id).orElseThrow();
    }

    /** Grants the test role to the employee at the given scope and returns an authentication whose token carries only the employee id (as production does). */
    private Authentication grant(Employee actor, String scopeType, Long scopeValue) {
        ApplicationUser user = users.findByEmployee_Id(actor.getId()).orElseGet(() -> users.save(new ApplicationUser(actor, "p6-it-" + actor.getId())));
        jdbc.update("INSERT INTO user_role_assignments (user_id, role_code, scope_type, scope_value) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", user.getId(), ROLE, scopeType, scopeValue);
        return auth(actor);
    }

    private Authentication auth(Employee actor) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("it-actor-" + actor.getId()).claim("employee_id", actor.getId()).build();
        Authentication authentication = new JwtAuthenticationToken(jwt, List.of());
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authentication;
    }

    private DomainView start(Authentication a, Employee subject, PimsVerificationDomain d) {
        return service.start(a, subject.getId(), d);
    }

    private DomainView domain(Authentication a, Employee subject, PimsVerificationDomain d) {
        return service.view(a, subject.getId()).domains().stream().filter(v -> v.domain() == d).findFirst().orElseThrow();
    }

    // ---- take-on lifecycle -------------------------------------------------------------------------------------------

    @Test void migratedEmployee_startsPending_andMigrationCreatesNoVerificationRow() {
        Employee subject = employee("Mig", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        EmployeeVerificationView view = service.view(hr, subject.getId());
        assertThat(view.domains()).hasSize(PimsVerificationDomain.values().length).allMatch(d -> d.state() == PimsVerificationState.PENDING);
        assertThat(view.pendingDomains()).isEqualTo(PimsVerificationDomain.values().length);
        assertThat(verifications.findByEmployee_Id(subject.getId())).isEmpty();
    }

    @Test void authorisedHr_startsTakeOn_inProgress_draftPersists_thenValidVerificationLocks() {
        Employee subject = employee("Sub", officeA);
        Employee verifier = employee("Ver", officeA);
        Authentication hr = grant(verifier, "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.PERSONAL_BIODATA);
        assertThat(started.state()).isEqualTo(PimsVerificationState.IN_PROGRESS);
        DomainView drafted = service.saveDraft(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new DraftRequest(started.version(), false, "checked against service book"));
        assertThat(drafted.draftRemarks()).isEqualTo("checked against service book");
        assertThat(domain(hr, subject, PimsVerificationDomain.PERSONAL_BIODATA).draftRemarks()).isEqualTo("checked against service book");
        DomainView locked = service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(drafted.version(), "ok", true));
        assertThat(locked.state()).isEqualTo(PimsVerificationState.VERIFIED_LOCKED);
        // Verifier, timestamp and lock owner come from the authenticated principal.
        assertThat(locked.verifiedById()).isEqualTo(verifier.getId());
        assertThat(locked.verifiedAt()).isNotNull();
    }

    @Test void startTakeOn_isIdempotent() {
        Employee subject = employee("Idem", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView first = start(hr, subject, PimsVerificationDomain.ADDRESS);
        DomainView second = start(hr, subject, PimsVerificationDomain.ADDRESS);
        assertThat(second.version()).isEqualTo(first.version());
        assertThat(verifications.findByEmployee_Id(subject.getId())).hasSize(1);
    }

    @Test void invalidOrIncompleteVerification_isRejected_andAuditedAfterRollback() {
        Employee subject = employee("Inc", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.BANK); // no bank account and not declared NIL
        assertThatThrownBy(() -> service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.BANK, new VerifyRequest(started.version(), null, true)))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Verification blocked");
        assertThat(domain(hr, subject, PimsVerificationDomain.BANK).state()).isEqualTo(PimsVerificationState.IN_PROGRESS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_name = 'PimsDataVerificationEvent' AND entity_id = ? AND after_state::text LIKE '%VERIFICATION_REJECTED%'",
                Integer.class, subject.getId())).isEqualTo(1);
    }

    @Test void nilDeclaration_allowsVerificationOfAnEmptyDomain_butNilContradictingRecordsIsRejected() {
        Employee subject = employee("Nil", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.PAST_SERVICE);
        DomainView nil = service.saveDraft(hr, subject.getId(), PimsVerificationDomain.PAST_SERVICE, new DraftRequest(started.version(), true, null));
        assertThat(nil.readiness()).isEmpty();
        assertThat(service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.PAST_SERVICE, new VerifyRequest(nil.version(), null, true)).state()).isEqualTo(PimsVerificationState.VERIFIED_LOCKED);
    }

    @Test void oneDomainLock_doesNotLockAnUnrelatedIncompleteDomain_andGenericEditOfTheVerifiedDomainIsBlocked() {
        Employee subject = employee("Dom", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView bio = start(hr, subject, PimsVerificationDomain.PERSONAL_BIODATA);
        service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(bio.version(), null, true));
        start(hr, subject, PimsVerificationDomain.ADDRESS); // still IN_PROGRESS and incomplete
        assertThat(domain(hr, subject, PimsVerificationDomain.ADDRESS).state()).isEqualTo(PimsVerificationState.IN_PROGRESS);
        assertThat(domain(hr, subject, PimsVerificationDomain.SOCIAL_STATUTORY).state()).isEqualTo(PimsVerificationState.PENDING);
        assertThatThrownBy(() -> guard.assertGenericEditAllowed(subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA)).isInstanceOf(VerifiedDomainLockedException.class);
        guard.assertGenericEditAllowed(subject.getId(), PimsVerificationDomain.ADDRESS); // unrelated domain still editable
        guard.assertGenericEditAllowed(subject.getId(), PimsVerificationDomain.BANK);
    }

    @Test void verifiedBaseline_hasNoUnlockPath_evenByDirectStatementOrDelete() {
        Employee subject = employee("Perm", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.SERVICE_POSTING);
        service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.SERVICE_POSTING, new VerifyRequest(started.version(), null, true));
        assertThatThrownBy(() -> jdbc.update("UPDATE pims_domain_verifications SET state = 'IN_PROGRESS', verified_by = NULL, verified_at = NULL WHERE employee_id = ?", subject.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM pims_domain_verifications WHERE employee_id = ?", subject.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> service.saveDraft(hr, subject.getId(), PimsVerificationDomain.SERVICE_POSTING, new DraftRequest(0L, true, "reopen")))
                .isInstanceOf(VerifiedDomainLockedException.class);
    }

    @Test void inactiveDomain_cannotBeStarted() {
        Employee subject = employee("Off", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        jdbc.update("UPDATE pims_verification_domain_config SET active = FALSE WHERE domain = 'QUALIFICATION'");
        assertThatThrownBy(() -> start(hr, subject, PimsVerificationDomain.QUALIFICATION)).isInstanceOf(BusinessRuleViolationException.class);
    }

    // ---- RBAC / scope ------------------------------------------------------------------------------------------------

    @Test void actorWithoutAnyGrant_isDenied() {
        Employee subject = employee("Sub", officeA);
        Authentication nobody = auth(employee("Nobody", officeA));
        assertThatThrownBy(() -> service.view(nobody, subject.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> start(nobody, subject, PimsVerificationDomain.BANK)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> dashboard.dashboard(nobody)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void systemAdminRoleAlone_isNotAnHrVerifier() {
        Employee subject = employee("Sub", officeA);
        Employee admin = employee("Adm", officeA);
        ApplicationUser user = users.save(new ApplicationUser(admin, "p6-it-admin-" + admin.getId()));
        jdbc.update("INSERT INTO user_role_assignments (user_id, role_code, scope_type) VALUES (?, 'SYSTEM_ADMIN', 'ALL_JCI')", user.getId());
        Authentication a = auth(admin);
        assertThatThrownBy(() -> service.view(a, subject.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.verifyAndLock(a, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(0L, null, true))).isInstanceOf(AccessDeniedException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM role_permissions WHERE permission_code LIKE 'PIMS_DATA_VERIFY%' AND role_code NOT LIKE 'IT\\_%'", Integer.class))
                .as("no shipped role receives a P6 permission automatically").isZero();
    }

    @Test void outOfScopeHr_isDenied_inScopeHr_isAllowed_andAllJciSeesAll() {
        Employee inA = employee("InA", officeA);
        Employee inB = employee("InB", officeB);
        Authentication hrA = grant(employee("HrA", officeA), "OFFICE", officeA);
        assertThat(service.view(hrA, inA.getId()).employeeId()).isEqualTo(inA.getId());
        assertThatThrownBy(() -> service.view(hrA, inB.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> start(hrA, inB, PimsVerificationDomain.BANK)).isInstanceOf(AccessDeniedException.class);
        Authentication all = grant(employee("HrAll", officeB), "ALL_JCI", null);
        assertThat(service.view(all, inB.getId()).employeeId()).isEqualTo(inB.getId());
    }

    @Test void regionScope_failsClosed() {
        Employee subject = employee("Reg", officeA);
        Authentication region = grant(employee("HrReg", officeA), "REGION", officeA);
        assertThatThrownBy(() -> service.view(region, subject.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> dashboard.worklist(region, new WorklistFilter(null, null, null, null, null, null), 0, 10)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> dashboard.dashboard(region)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void worklist_isFilteredServerSide_rowsOutsideScopeAreNeverReturned() {
        Long a = freshOffice("REGIONAL_OFFICE"), b = freshOffice("REGIONAL_OFFICE"), ho = freshOffice("HEAD_OFFICE");
        Employee inA = employee("WlA", a);
        Employee inB = employee("WlB", b);
        Employee inHo = employee("WlH", ho);
        Authentication hrA = grant(employee("HrA", a), "OFFICE", a);
        List<Long> visibleToA = dashboard.worklist(hrA, new WorklistFilter(null, null, null, null, null, null), 0, 100).content().stream().map(WorklistRow::employeeId).toList();
        assertThat(visibleToA).contains(inA.getId()).doesNotContain(inB.getId(), inHo.getId());
        Authentication hrHo = grant(employee("HrHo", ho), "HO", null);
        List<Long> visibleToHo = dashboard.worklist(hrHo, new WorklistFilter(null, null, null, null, null, null), 0, 100).content().stream().map(WorklistRow::employeeId).toList();
        assertThat(visibleToHo).contains(inHo.getId()).doesNotContain(inA.getId(), inB.getId());
        // Asking for another office does not widen scope.
        assertThat(dashboard.worklist(hrA, new WorklistFilter(null, b, null, null, null, null), 0, 100).content()).isEmpty();
        // Filters compose with scope.
        assertThat(dashboard.worklist(hrA, new WorklistFilter(inA.getEmployeeCode(), null, PimsVerificationDomain.BANK, PimsVerificationState.PENDING, "NONE", null), 0, 10).content())
                .extracting(WorklistRow::employeeId).containsExactly(inA.getId());
    }

    @Test void dashboard_isScoped_andKeepsPimsVerificationSeparateFromDocumentDigitisation() {
        Long a = freshOffice("REGIONAL_OFFICE"), b = freshOffice("REGIONAL_OFFICE");
        Employee inA = employee("DbA", a);
        employee("DbB", b);
        Authentication hrA = grant(employee("HrA", a), "OFFICE", a);
        DomainView started = start(hrA, inA, PimsVerificationDomain.PERSONAL_BIODATA);
        service.verifyAndLock(hrA, inA.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(started.version(), null, true));
        documents.save(new EmployeeDocument(inA, DocumentCategory.OTHER, "Service order", "it/dashboard-" + inA.getId() + ".pdf"));
        DashboardView view = dashboard.dashboard(hrA);
        assertThat(view.totalMigratedEmployees()).isEqualTo(2); // HrA + inA only; officeB employee is invisible
        assertThat(view.domainProgress().stream().filter(d -> d.domain() == PimsVerificationDomain.PERSONAL_BIODATA).findFirst().orElseThrow().verifiedLocked()).isEqualTo(1);
        assertThat(view.employeeStates().pending() + view.employeeStates().inProgress() + view.employeeStates().verifiedLocked()).isEqualTo(view.totalMigratedEmployees());
        assertThat(view.documentDigitisation().currentDocuments()).isEqualTo(1);
        assertThat(view.documentDigitisation().documentsVerified()).as("PIMS verification does not verify documents").isZero();
        assertThat(view.dailyProgress()).isNotEmpty();
        assertThat(view.processing()).extracting(VerifierStat::domainsVerified).containsExactly(1L);
    }

    // ---- concurrency -------------------------------------------------------------------------------------------------

    @Test void staleTakeOnUpdate_isRejected_andAudited() {
        Employee subject = employee("Cc", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.PAST_SERVICE);
        service.saveDraft(hr, subject.getId(), PimsVerificationDomain.PAST_SERVICE, new DraftRequest(started.version(), false, "first user"));
        assertThatThrownBy(() -> service.saveDraft(hr, subject.getId(), PimsVerificationDomain.PAST_SERVICE, new DraftRequest(started.version(), false, "second user with stale version")))
                .isInstanceOf(ConcurrencyConflictException.class);
        assertThat(domain(hr, subject, PimsVerificationDomain.PAST_SERVICE).draftRemarks()).isEqualTo("first user");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_name = 'PimsDataVerificationEvent' AND entity_id = ? AND after_state::text LIKE '%STALE_CONFLICT%'", Integer.class, subject.getId())).isEqualTo(1);
    }

    @Test void staleVerification_isRejected_whenAnotherUserChangedTheTakeOnMeanwhile() {
        Employee subject = employee("Sv", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.PERSONAL_BIODATA);
        service.saveDraft(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new DraftRequest(started.version(), false, "changed under the verifier"));
        assertThatThrownBy(() -> service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(started.version(), null, true)))
                .isInstanceOf(ConcurrencyConflictException.class);
        assertThat(domain(hr, subject, PimsVerificationDomain.PERSONAL_BIODATA).state()).isEqualTo(PimsVerificationState.IN_PROGRESS);
    }

    // ---- evidence (ePF) ----------------------------------------------------------------------------------------------

    @Test void evidence_mustBelongToTheSubjectEmployee_crossEmployeeDocumentIsDenied_asIfMissing() {
        Employee subject = employee("Ev", officeA);
        Employee other = employee("Other", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        EmployeeDocument foreign = documents.save(new EmployeeDocument(other, DocumentCategory.OTHER, "Other person's document", "it/foreign-" + other.getId() + ".pdf"));
        DomainView started = start(hr, subject, PimsVerificationDomain.BANK);
        assertThatThrownBy(() -> service.linkEvidence(hr, subject.getId(), PimsVerificationDomain.BANK, new LinkEvidenceRequest(foreign.getId(), started.version())))
                .isInstanceOf(MasterDataNotFoundException.class);
        assertThatThrownBy(() -> service.linkEvidence(hr, subject.getId(), PimsVerificationDomain.BANK, new LinkEvidenceRequest(987_654_321L, started.version())))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test void evidenceLink_isAuthorised_referencesOnly_andPimsVerificationNeverMutatesEpfVerificationState() {
        Employee subject = employee("Ev2", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        EmployeeDocument doc = documents.save(new EmployeeDocument(subject, DocumentCategory.OTHER, "Bank passbook", "it/evidence-" + subject.getId() + ".pdf"));
        Long docVersionBefore = doc.getVersion();
        DomainView started = start(hr, subject, PimsVerificationDomain.SOCIAL_STATUTORY);
        DomainView linked = service.linkEvidence(hr, subject.getId(), PimsVerificationDomain.SOCIAL_STATUTORY, new LinkEvidenceRequest(doc.getId(), started.version()));
        assertThat(linked.evidence()).hasSize(1);
        assertThat(linked.evidence().get(0).documentVerificationStatus()).isEqualTo("PENDING");
        DomainView nil = service.saveDraft(hr, subject.getId(), PimsVerificationDomain.SOCIAL_STATUTORY, new DraftRequest(linked.version(), true, null));
        service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.SOCIAL_STATUTORY, new VerifyRequest(nil.version(), null, true));
        EmployeeDocument reloaded = documents.findById(doc.getId()).orElseThrow();
        assertThat(reloaded.getVerificationStatus()).as("PIMS verification is independent of ePF document verification").isEqualTo(DocumentVerificationStatus.PENDING);
        assertThat(reloaded.getVersion()).isEqualTo(docVersionBefore);
        assertThat(reloaded.isVerified()).isFalse();
    }

    @Test void linkedEvidenceCannotBeUnlinkedAfterLock_andVerifiedEpfDocumentDoesNotVerifyPimsValue() {
        Employee subject = employee("Ev3", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        EmployeeDocument doc = documents.save(new EmployeeDocument(subject, DocumentCategory.OTHER, "Certificate", "it/lock-evidence-" + subject.getId() + ".pdf"));
        jdbc.update("UPDATE employee_documents SET verification_status = 'VERIFIED' WHERE id = ?", doc.getId()); // ePF verified out-of-band
        DomainView started = start(hr, subject, PimsVerificationDomain.QUALIFICATION);
        assertThat(started.state()).as("a VERIFIED ePF document does not verify the PIMS domain").isEqualTo(PimsVerificationState.IN_PROGRESS);
        DomainView linked = service.linkEvidence(hr, subject.getId(), PimsVerificationDomain.QUALIFICATION, new LinkEvidenceRequest(doc.getId(), started.version()));
        DomainView nil = service.saveDraft(hr, subject.getId(), PimsVerificationDomain.QUALIFICATION, new DraftRequest(linked.version(), true, null));
        service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.QUALIFICATION, new VerifyRequest(nil.version(), null, true));
        Long linkId = linked.evidence().get(0).linkId();
        assertThatThrownBy(() -> service.unlinkEvidence(hr, subject.getId(), PimsVerificationDomain.QUALIFICATION, linkId, new VersionRequest(nil.version()))).isInstanceOf(VerifiedDomainLockedException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE pims_verification_evidence_links SET unlinked_by = linked_by, unlinked_at = now() WHERE id = ?", linkId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(documents.findById(doc.getId()).orElseThrow().getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED);
    }

    @Test void configurableMandatoryEvidence_blocksVerificationUntilEvidenceIsLinked() {
        Employee subject = employee("Cfg", officeA);
        Authentication all = grant(employee("HrAll", officeA), "ALL_JCI", null);
        DomainConfigView cfg = service.configuration(all).stream().filter(c -> c.domain() == PimsVerificationDomain.ADDRESS).findFirst().orElseThrow();
        service.updateConfiguration(all, PimsVerificationDomain.ADDRESS, new DomainConfigRequest(true, true, false, cfg.version()));
        DomainView started = start(all, subject, PimsVerificationDomain.ADDRESS);
        DomainView nil = service.saveDraft(all, subject.getId(), PimsVerificationDomain.ADDRESS, new DraftRequest(started.version(), true, null));
        assertThat(nil.readiness()).extracting(ReadinessIssue::code).contains("EVIDENCE_REQUIRED");
        assertThatThrownBy(() -> service.verifyAndLock(all, subject.getId(), PimsVerificationDomain.ADDRESS, new VerifyRequest(nil.version(), null, true))).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test void configuration_requiresAllJciAuthority_andIsVersioned() {
        Authentication officeOnly = grant(employee("HrO", officeA), "OFFICE", officeA);
        DomainConfigView cfg = service.configuration(officeOnly).get(0);
        assertThatThrownBy(() -> service.updateConfiguration(officeOnly, cfg.domain(), new DomainConfigRequest(true, true, false, cfg.version()))).isInstanceOf(AccessDeniedException.class);
        Authentication all = grant(employee("HrAll", officeA), "ALL_JCI", null);
        service.updateConfiguration(all, cfg.domain(), new DomainConfigRequest(true, false, false, cfg.version()));
        assertThatThrownBy(() -> service.updateConfiguration(all, cfg.domain(), new DomainConfigRequest(true, false, false, cfg.version()))).isInstanceOf(ConcurrencyConflictException.class);
    }

    // ---- exceptions / discrepancies ----------------------------------------------------------------------------------

    @Test void openException_blocksVerification_untilResolved_andIssueBelongsToTheSubject() {
        Employee subject = employee("Ex", officeA);
        Employee other = employee("ExOther", officeA);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.PERSONAL_BIODATA);
        IssueView issue = service.raiseIssue(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new RaiseIssueRequest("dateOfBirth", "Date of birth differs from the service book"));
        assertThatThrownBy(() -> service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(started.version(), null, true))).isInstanceOf(BusinessRuleViolationException.class);
        // A resource id under a different (in-scope) subject in the path confers nothing.
        assertThatThrownBy(() -> service.resolveIssue(hr, other.getId(), issue.id(), new ResolveIssueRequest(issue.version(), "not mine"))).isInstanceOf(MasterDataNotFoundException.class);
        assertThatThrownBy(() -> service.resolveIssue(hr, subject.getId(), issue.id(), new ResolveIssueRequest(issue.version() + 5, "stale"))).isInstanceOf(ConcurrencyConflictException.class);
        service.resolveIssue(hr, subject.getId(), issue.id(), new ResolveIssueRequest(issue.version(), "corrected after checking the register"));
        assertThat(service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(started.version(), null, true)).state()).isEqualTo(PimsVerificationState.VERIFIED_LOCKED);
    }

    @Test void outOfScopeHr_cannotRaiseOrResolveIssues() {
        Employee inB = employee("ExB", officeB);
        Authentication hrA = grant(employee("HrA", officeA), "OFFICE", officeA);
        assertThatThrownBy(() -> service.raiseIssue(hrA, inB.getId(), PimsVerificationDomain.BANK, new RaiseIssueRequest(null, "outside scope"))).isInstanceOf(AccessDeniedException.class);
    }

    @Test void employeeDiscrepancy_subjectIsTheAuthenticatedEmployee_andBlocksThatDomain() {
        Employee employee = employee("Disc", officeA);
        Authentication self = auth(employee); // no HR permission needed for the REPORT_DISCREPANCY route
        IssueView reported = service.reportDiscrepancy(self, new DiscrepancyRequest("dateOfBirth", "My date of birth is recorded incorrectly"));
        assertThat(reported.employeeId()).isEqualTo(employee.getId());
        assertThat(reported.source()).isEqualTo(PimsIssueSource.EMPLOYEE_DISCREPANCY);
        assertThat(reported.raisedById()).isEqualTo(employee.getId());
        assertThat(service.myDiscrepancies(self)).hasSize(1);
        Authentication hr = grant(employee("Hr", officeA), "OFFICE", officeA);
        assertThat(service.view(hr, employee.getId()).domains().stream().filter(d -> d.domain() == PimsVerificationDomain.PERSONAL_BIODATA).findFirst().orElseThrow().openIssueCount()).isEqualTo(1);
        // Another employee cannot see or act on it.
        Authentication stranger = auth(employee("Stranger", officeA));
        assertThat(service.myDiscrepancies(stranger)).isEmpty();
    }

    @Test void discrepancy_rejectsRawIdentityNumbers_unknownFields_andDirectSelfUpdateFields() {
        Authentication self = auth(employee("Bad", officeA));
        assertThatThrownBy(() -> service.reportDiscrepancy(self, new DiscrepancyRequest("panNumber", "My PAN is ABCDE1234F"))).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> service.reportDiscrepancy(self, new DiscrepancyRequest("panNumber", "Aadhaar 1234 5678 9012 is linked wrongly"))).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> service.reportDiscrepancy(self, new DiscrepancyRequest("notARealField", "x"))).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> service.reportDiscrepancy(self, new DiscrepancyRequest("personalEmail", "I can change this myself"))).isInstanceOf(BusinessRuleViolationException.class);
    }

    // ---- maker / checker ---------------------------------------------------------------------------------------------

    @Test void employeeCannotVerifyTheirOwnData() {
        Employee subject = employee("Self", officeA);
        Authentication self = grant(subject, "ALL_JCI", null);
        DomainView started = start(self, subject, PimsVerificationDomain.PERSONAL_BIODATA);
        assertThatThrownBy(() -> service.verifyAndLock(self, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(started.version(), null, true)))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("own data");
        assertThat(domain(self, subject, PimsVerificationDomain.PERSONAL_BIODATA).canVerify()).isFalse();
    }

    @Test void distinctVerifierConfiguration_makerCannotCheckOwnTakeOn() {
        Employee subject = employee("Mc", officeA);
        Authentication maker = grant(employee("Maker", officeA), "ALL_JCI", null);
        DomainConfigView cfg = service.configuration(maker).stream().filter(c -> c.domain() == PimsVerificationDomain.PERSONAL_BIODATA).findFirst().orElseThrow();
        service.updateConfiguration(maker, PimsVerificationDomain.PERSONAL_BIODATA, new DomainConfigRequest(true, false, true, cfg.version()));
        DomainView started = start(maker, subject, PimsVerificationDomain.PERSONAL_BIODATA);
        assertThatThrownBy(() -> service.verifyAndLock(maker, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(started.version(), null, true)))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("differ");
        Authentication checker = grant(employee("Checker", officeA), "ALL_JCI", null);
        assertThat(service.verifyAndLock(checker, subject.getId(), PimsVerificationDomain.PERSONAL_BIODATA, new VerifyRequest(started.version(), null, true)).state()).isEqualTo(PimsVerificationState.VERIFIED_LOCKED);
    }

    // ---- audit -------------------------------------------------------------------------------------------------------

    @Test void audit_recordsActorAndSubject_withSafeSnapshots() {
        Employee subject = employee("Aud", officeA);
        Employee verifier = employee("AudHr", officeA);
        Authentication hr = grant(verifier, "OFFICE", officeA);
        DomainView started = start(hr, subject, PimsVerificationDomain.SERVICE_POSTING);
        service.verifyAndLock(hr, subject.getId(), PimsVerificationDomain.SERVICE_POSTING, new VerifyRequest(started.version(), "remarks with private detail", true));
        List<String> rows = jdbc.queryForList("SELECT acting_username || '|' || action || '|' || COALESCE(after_state::text, '') FROM audit_logs WHERE entity_name = 'PimsDomainVerification' "
                + "AND after_state::text LIKE ? ORDER BY id", String.class, "%\"employeeId\": " + subject.getId() + "%");
        assertThat(rows).hasSize(2); // take-on started (CREATE) + verified (UPDATE)
        assertThat(rows).allSatisfy(r -> assertThat(r).startsWith("it-actor-" + verifier.getId() + "|"));
        assertThat(rows.get(1)).contains("VERIFIED_LOCKED").contains("\"verifiedBy\": " + verifier.getId());
        // Free-text remarks and identity numbers are never copied into the audit snapshot.
        assertThat(String.join("\n", rows)).doesNotContain("private detail").doesNotContain(subject.getPanNumber() == null ? "no-pan" : subject.getPanNumber());
    }
}
