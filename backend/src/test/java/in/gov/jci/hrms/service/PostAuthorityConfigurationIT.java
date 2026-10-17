package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostAuthorityConfigurationApprovalDto;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationRequestResponse;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationSubmitDto;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestType;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * POST-08 end-to-end: proves the V147 Flyway migration applies cleanly and its DB constraints
 * (scope-shape CHECKs, the deferred requests&lt;-&gt;configuration FK, per-scope partial unique
 * indexes) behave as designed, against the isolated per-suite Testcontainers PostgreSQL - never
 * the shared jcihrms database (see [[p7-business-selectors]] / the POST-08 release gate: this
 * migration is NOT applied to the operational database by this or any other test here).
 */
@SpringBootTest
class PostAuthorityConfigurationIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 200_000));

    @Autowired private PostAuthorityConfigurationService service;
    @Autowired private PostAuthorityResolver resolver;
    @Autowired private SupervisorResolutionService supervisorResolutionService;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private PostIncumbencyRepository incumbencyRepository;
    @Autowired private PostAuditEventRepository auditEventRepository;

    private Department dept;
    private Designation designation;
    private String token;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        token = "AUTH" + n;
        dept = departmentRepository.save(new Department("D" + n, "Department " + token));
        designation = designationRepository.save(new Designation("Designation " + token));
    }

    private PostMaster post(String suffix) {
        PostMaster p = new PostMaster("PC-" + token + "-" + suffix, "Post " + suffix + " " + token, dept, designation, true);
        p.setPostNumber(String.format("%010d", SEQ.incrementAndGet()));
        return postMasterRepository.save(p);
    }

    private Employee employee(String suffix) {
        Employee e = new Employee(token + "-" + suffix, "First" + suffix, "Last", suffix + "." + token + "@x.test",
                LocalDate.of(2020, 1, 1), dept, designation);
        // The convenience constructor hardcodes cpfAcNo/panNumber to fixed values; give each
        // fixture employee its own so several can be saved in one test without tripping the
        // active-CPF / active-PAN unique indexes.
        int n = SEQ.incrementAndGet();
        e.setCpfAcNo("CPF" + n);
        e.setPanNumber("ABCTE" + String.format("%04d", n % 10000) + "F");
        return employeeRepository.save(e);
    }

    private void occupy(PostMaster post, Employee employee, AssignmentType type) {
        incumbencyRepository.save(new PostIncumbency(post, employee, type, LocalDate.of(2020, 1, 1)));
    }

    // ---------------------------------------------------------------- CREATE happy path

    /**
     * Reproduces the organisation-wide path used by the Authority Management screen.  Unlike a
     * Director, HEAD_OF_ORGANISATION deliberately has no department, regional-office or DPC
     * scope, so this protects the null-scope persistence and audit path from regressing.
     */
    @Test
    void createSubmitApprove_headOfOrganisation_withSeparateMakerAndChecker_succeeds() {
        PostMaster managingDirectorPost = post("MD");
        Employee managingDirector = employee("md");
        occupy(managingDirectorPost, managingDirector, AssignmentType.SUBSTANTIVE);

        PostAuthorityConfigurationRequestResponse draft = service.createDraft(
                PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityConfigurationRequestType.CREATE,
                managingDirectorPost.getId(), null, "ps2799@jcimail.in");
        PostAuthorityConfigurationRequestResponse submitted = service.submit(draft.id(),
                new PostAuthorityConfigurationSubmitDto(null, null, null, null,
                        LocalDate.of(2026, 9, 1), null, "1", "Authority order"),
                "ps2799@jcimail.in");

        PostAuthorityConfigurationRequestResponse approved = service.approve(submitted.id(),
                new PostAuthorityConfigurationApprovalDto(submitted.version(), "confirmed"),
                "saumyadeep@jcimail.in");

        assertThat(approved.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.APPROVED);
        assertThat(auditEventRepository.findAll().stream()
                .filter(event -> approved.requestNumber().equals(event.getRequestRef()))
                .findFirst().orElseThrow().getPostNumber()).isEqualTo(managingDirectorPost.getPostNumber());
        assertThat(resolver.resolve(PostAuthorityType.HEAD_OF_ORGANISATION,
                new PostAuthorityResolver.ScopeKey(null, null, null), LocalDate.of(2026, 9, 1)).holder().getId())
                .isEqualTo(managingDirector.getId());
    }

    @Test
    void createSubmitApprove_director_resolvesSubstantiveIncumbent() {
        PostMaster directorPost = post("DIR");
        Employee director = employee("dir");
        occupy(directorPost, director, AssignmentType.SUBSTANTIVE);

        PostAuthorityConfigurationRequestResponse draft = service.createDraft(
                PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.CREATE, directorPost.getId(), null, "maker@jci");
        PostAuthorityConfigurationRequestResponse submitted = service.submit(draft.id(),
                new PostAuthorityConfigurationSubmitDto(dept.getId(), null, null, null,
                        LocalDate.of(2026, 1, 1), null, "ORDER/" + token, "initial appointment"),
                "maker@jci");
        assertThat(submitted.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.SUBMITTED);

        PostAuthorityConfigurationRequestResponse approved = service.approve(submitted.id(),
                new PostAuthorityConfigurationApprovalDto(submitted.version(), "confirmed"), "checker@jci");
        assertThat(approved.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.APPROVED);

        PostAuthorityResolver.Resolution resolution = resolver.resolve(
                PostAuthorityType.DIRECTOR, PostAuthorityResolver.ScopeKey.department(dept.getId()), LocalDate.of(2026, 2, 1));
        assertThat(resolution.isResolved()).isTrue();
        assertThat(resolution.holder().getId()).isEqualTo(director.getId());
        assertThat(resolution.post().getId()).isEqualTo(directorPost.getId());
    }

    // ---------------------------------------------------------------- DEASSIGN happy path: never deletes

    @Test
    void deassign_endDatesConfiguration_neverDeletes_resolverBecomesVacant() {
        // DIRECTOR is exercised here (department-scoped, no extra master data needed) rather than
        // REGIONAL_MANAGER/DPC_MANAGER, which would need a Regional Office/DPC fixture too.
        PostMaster directorPost = post("DIR2");
        Employee directorHolder = employee("dir2");
        occupy(directorPost, directorHolder, AssignmentType.SUBSTANTIVE);

        PostAuthorityConfigurationRequestResponse draft = service.createDraft(
                PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.CREATE, directorPost.getId(), null, "maker@jci");
        PostAuthorityConfigurationRequestResponse submitted = service.submit(draft.id(),
                new PostAuthorityConfigurationSubmitDto(dept.getId(), null, null, null,
                        LocalDate.of(2026, 1, 1), null, "ORDER/" + token, null),
                "maker@jci");
        service.approve(submitted.id(), new PostAuthorityConfigurationApprovalDto(submitted.version(), null), "checker@jci");

        var register = service.getCurrentRegister(PostAuthorityType.DIRECTOR, dept.getId(), null, null, null, null,
                org.springframework.data.domain.Pageable.unpaged());
        Long configurationId = register.getContent().get(0).id();

        PostAuthorityConfigurationRequestResponse deassignDraft = service.createDraft(
                PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.DEASSIGN, directorPost.getId(), configurationId, "maker2@jci");
        PostAuthorityConfigurationRequestResponse deassignSubmitted = service.submit(deassignDraft.id(),
                new PostAuthorityConfigurationSubmitDto(null, null, null, null, null,
                        LocalDate.of(2026, 6, 1), "ORDER/" + token + "/DEASSIGN", "post-holder retired"),
                "maker2@jci");
        service.approve(deassignSubmitted.id(),
                new PostAuthorityConfigurationApprovalDto(deassignSubmitted.version(), "confirmed"), "checker2@jci");

        // Row is preserved in history, only end-dated.
        var history = service.getConfigurationHistory(directorPost.getId());
        assertThat(history).hasSize(1);
        assertThat(history.get(0).id()).isEqualTo(configurationId);
        assertThat(history.get(0).effectiveTo()).isEqualTo(LocalDate.of(2026, 6, 1));

        PostAuthorityResolver.Resolution afterDeassign = resolver.resolve(
                PostAuthorityType.DIRECTOR, PostAuthorityResolver.ScopeKey.department(dept.getId()), LocalDate.of(2026, 7, 1));
        assertThat(afterDeassign.status()).isEqualTo(PostAuthorityResolver.ResolutionStatus.VACANT);

        // But it was RESOLVED while still effective, before the deassignment date.
        PostAuthorityResolver.Resolution beforeDeassign = resolver.resolve(
                PostAuthorityType.DIRECTOR, PostAuthorityResolver.ScopeKey.department(dept.getId()), LocalDate.of(2026, 3, 1));
        assertThat(beforeDeassign.isResolved()).isTrue();
    }

    // ---------------------------------------------------------------- duplicate scope conflict

    @Test
    void secondDirectorForSameDepartment_conflictsUntilFirstIsDeassigned() {
        PostMaster firstPost = post("D1");
        PostMaster secondPost = post("D2");

        approveDirectorCreate(firstPost, dept, "maker@jci", "checker@jci");

        PostAuthorityConfigurationRequestResponse draft2 = service.createDraft(
                PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.CREATE, secondPost.getId(), null, "maker3@jci");
        PostAuthorityConfigurationRequestResponse submitted2 = service.submit(draft2.id(),
                new PostAuthorityConfigurationSubmitDto(dept.getId(), null, null, null,
                        LocalDate.of(2026, 1, 1), null, "ORDER/" + token + "/2", null),
                "maker3@jci");

        assertThatThrownBy(() -> service.approve(submitted2.id(),
                new PostAuthorityConfigurationApprovalDto(submitted2.version(), null), "checker3@jci"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining("already exists");
    }

    // ---------------------------------------------------------------- HOD precedence walk

    @Test
    void hod_precedenceWalk_movesAuthorityWhenSeniorPostEmpties() {
        PostMaster senior = post("HODSR");
        PostMaster junior = post("HODJR");
        Employee juniorHolder = employee("jr");
        occupy(junior, juniorHolder, AssignmentType.SUBSTANTIVE);

        approveHodCreate(senior, dept, 1, "makerA@jci", "checkerA@jci");
        approveHodCreate(junior, dept, 2, "makerB@jci", "checkerB@jci");

        // Senior post is vacant (no incumbency saved) -> authority falls to the junior post.
        PostAuthorityResolver.Resolution r1 = resolver.resolve(
                PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(dept.getId()), LocalDate.of(2026, 3, 1));
        assertThat(r1.holder().getId()).isEqualTo(juniorHolder.getId());

        // Senior post fills -> authority automatically moves there, no re-configuration needed.
        Employee seniorHolder = employee("sr");
        occupy(senior, seniorHolder, AssignmentType.SUBSTANTIVE);
        PostAuthorityResolver.Resolution r2 = resolver.resolve(
                PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(dept.getId()), LocalDate.of(2026, 3, 1));
        assertThat(r2.holder().getId()).isEqualTo(seniorHolder.getId());
    }

    // ---------------------------------------------------------------- self-approval guard

    @Test
    void selfApproval_rejectedEndToEnd() {
        PostMaster directorPost = post("SELF");
        PostAuthorityConfigurationRequestResponse draft = service.createDraft(
                PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.CREATE, directorPost.getId(), null, "same@jci");
        PostAuthorityConfigurationRequestResponse submitted = service.submit(draft.id(),
                new PostAuthorityConfigurationSubmitDto(dept.getId(), null, null, null,
                        LocalDate.of(2026, 1, 1), null, "ORDER/" + token, null),
                "same@jci");

        assertThatThrownBy(() -> service.approve(submitted.id(),
                new PostAuthorityConfigurationApprovalDto(submitted.version(), null), "same@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    // ---------------------------------------------------------------- helpers

    private void approveDirectorCreate(PostMaster post, Department department, String maker, String checker) {
        PostAuthorityConfigurationRequestResponse draft = service.createDraft(
                PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.CREATE, post.getId(), null, maker);
        PostAuthorityConfigurationRequestResponse submitted = service.submit(draft.id(),
                new PostAuthorityConfigurationSubmitDto(department.getId(), null, null, null,
                        LocalDate.of(2026, 1, 1), null, "ORDER/" + token, null),
                maker);
        service.approve(submitted.id(), new PostAuthorityConfigurationApprovalDto(submitted.version(), null), checker);
    }

    private void approveHodCreate(PostMaster post, Department department, int precedence, String maker, String checker) {
        PostAuthorityConfigurationRequestResponse draft = service.createDraft(
                PostAuthorityType.HOD, PostAuthorityConfigurationRequestType.CREATE, post.getId(), null, maker);
        PostAuthorityConfigurationRequestResponse submitted = service.submit(draft.id(),
                new PostAuthorityConfigurationSubmitDto(department.getId(), null, null, precedence,
                        LocalDate.of(2026, 1, 1), null, "ORDER/" + token + "/" + precedence, null),
                maker);
        service.approve(submitted.id(), new PostAuthorityConfigurationApprovalDto(submitted.version(), null), checker);
    }

    // ---------------------------------------------------------------- SupervisorResolutionService: safe HoD fallback, end-to-end

    @Test
    void supervisorResolution_fallsBackToHierarchy_whenNoHodAuthorityConfiguredForDepartment() {
        // No POST-08 HOD configuration exists for `dept` at all - the shortcut must not apply,
        // and resolveSupervisor() must fall through to the ordinary post-reporting hierarchy walk.
        PostMaster managerPost = post("MGR");
        PostMaster staffPost = post("STAFF");
        staffPost.setOperationalReportingPost(managerPost);
        staffPost = postMasterRepository.save(staffPost);
        Employee staff = employee("staff");
        Employee manager = employee("mgr");
        occupy(staffPost, staff, AssignmentType.SUBSTANTIVE);
        occupy(managerPost, manager, AssignmentType.SUBSTANTIVE);

        var resolved = supervisorResolutionService.resolveSupervisor(staff.getId());

        assertThat(resolved).isPresent();
        assertThat(resolved.get().employee().getId()).isEqualTo(manager.getId());
    }

    @Test
    void supervisorResolution_routesToConfiguredHod_whenResolved() {
        PostMaster hodPost = post("HOD");
        Employee staff = employee("staff2");
        Employee hod = employee("hod1");
        occupy(hodPost, hod, AssignmentType.SUBSTANTIVE);
        // staff has no post of their own in this scenario - only the department-level HOD
        // authority matters for resolveSupervisor()'s shortcut.
        approveHodCreate(hodPost, dept, 1, "maker1@jci", "checker1@jci");

        var resolved = supervisorResolutionService.resolveSupervisor(staff.getId());

        assertThat(resolved).isPresent();
        assertThat(resolved.get().employee().getId()).isEqualTo(hod.getId());
        assertThat(resolved.get().post().getId()).isEqualTo(hodPost.getId());
    }

    @Test
    void supervisorResolution_failsClosed_whenHodAuthorityConfiguredButPostVacant() {
        // A HOD post IS approved for `dept`, but nobody currently occupies it: this must fail
        // closed (PostAuthorityResolutionException), never silently fall back to the hierarchy walk.
        PostMaster hodPost = post("HODVAC");
        Employee staff = employee("staff3");
        approveHodCreate(hodPost, dept, 1, "maker2@jci", "checker2@jci");
        // hodPost is deliberately left with no incumbency.

        assertThatThrownBy(() -> supervisorResolutionService.resolveSupervisor(staff.getId()))
                .isInstanceOf(in.gov.jci.hrms.exception.PostAuthorityResolutionException.class);
    }
}
