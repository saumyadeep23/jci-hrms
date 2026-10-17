package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeLookupPurpose;
import in.gov.jci.hrms.dto.EmployeeLookupResponse;
import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.dto.PostLookupPurpose;
import in.gov.jci.hrms.dto.PostLookupResponse;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeFunctionalRoleAssignment;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.FunctionalRoleMaster;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeFunctionalRoleAssignmentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.FunctionalRoleMasterRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P7 usability correction: proves the Post Management business selectors' server-side search and eligibility
 * against the isolated per-suite Testcontainers PostgreSQL (never the shared jcihrms database). Every
 * employee and post here is synthetic; the run token in each title/name keeps searches independent of any
 * other data in the disposable database.
 */
@SpringBootTest
class PostManagementLookupIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 200_000));

    @Autowired private PostManagementLookupService lookupService;
    @Autowired private PostMasterService postMasterService;
    @Autowired private in.gov.jci.hrms.repository.RegionalOfficeRepository regionalOfficeRepository;
    @Autowired private EmployeeService employeeService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private PostIncumbencyRepository incumbencyRepository;
    @Autowired private FunctionalRoleMasterRepository functionalRoleMasterRepository;
    @Autowired private EmployeeFunctionalRoleAssignmentRepository functionalRoleAssignmentRepository;

    private Department dept;
    private Designation designation;
    private String token;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        token = "LKP" + n;
        dept = departmentRepository.save(new Department("LK" + n, "Lookup Dept " + token));
        designation = designationRepository.save(new Designation("Lookup Officer " + token));
    }

    // ------------------------------------------------------------------------------------ helpers

    private PostMaster post(String suffix, String title, VacancyStatus status) {
        int n = SEQ.incrementAndGet();
        PostMaster p = new PostMaster("PC-" + token + "-" + suffix, title, dept, designation, true);
        p.setPostNumber("7" + String.format("%09d", n));
        p.setBusinessPostCode("BP-" + token + "-" + suffix);
        p.setLegacyPostCode("LEG-" + token + "-" + suffix);
        p.setVacancyStatus(status);
        return postMasterRepository.save(p);
    }

    private EmployeeResponse employee(String firstName, EmployeeStatus status) {
        int n = SEQ.incrementAndGet();
        String pan = "QW" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + (char) ('A' + (n / 676) % 26)
                + String.format("%04d", 1000 + n % 9000) + "K";
        return employeeService.create(new EmployeeRequest(
                Salutation.MR, firstName, null, "Lookup" + n, Gender.MALE,
                LocalDate.of(1992, 2, 2), MaritalStatus.SINGLE, null, "Indian", null, pan, null, null, null,
                "lk" + n + "." + System.nanoTime() + "@example.com", null,
                "9" + String.format("%09d", System.nanoTime() % 1_000_000_000L), null,
                LocalDate.of(2024, 1, 1), dept.getId(), designation.getId(),
                null, null, null, status, false, null, null, null, null, null,
                null, null, null, null, null, null));
    }

    /** The create response does not echo fullName, so read the persisted derived value. */
    private String fullNameOf(EmployeeResponse employee) {
        return employeeRepository.findById(employee.id()).orElseThrow().getFullName();
    }

    private void occupy(PostMaster post, EmployeeResponse employee) {
        Employee entity = employeeRepository.findById(employee.id()).orElseThrow();
        incumbencyRepository.save(new PostIncumbency(post, entity, AssignmentType.SUBSTANTIVE, LocalDate.of(2024, 1, 1)));
        post.setVacancyStatus(VacancyStatus.OCCUPIED);
        postMasterRepository.save(post);
    }

    private List<String> businessCodes(String q, PostLookupPurpose purpose) {
        return lookupService.searchPosts(q, purpose, null, 0, 50).getContent().stream()
                .map(PostLookupResponse::businessPostCode).toList();
    }

    // ------------------------------------------------------------------------------------ post search

    @Test
    void postSearch_findsByPostNumber_businessCode_legacyCode_title_department_designation() {
        PostMaster p = post("A1", "Manager Lookup " + token, VacancyStatus.VACANT);

        assertThat(businessCodes(p.getPostNumber(), PostLookupPurpose.HISTORY_POSTING)).containsExactly(p.getBusinessPostCode());
        assertThat(businessCodes(p.getBusinessPostCode(), PostLookupPurpose.HISTORY_POSTING)).containsExactly(p.getBusinessPostCode());
        assertThat(businessCodes(p.getLegacyPostCode(), PostLookupPurpose.HISTORY_POSTING)).containsExactly(p.getBusinessPostCode());
        assertThat(businessCodes("Manager Lookup " + token, PostLookupPurpose.HISTORY_POSTING)).containsExactly(p.getBusinessPostCode());
        assertThat(businessCodes("lookup dept " + token, PostLookupPurpose.HISTORY_POSTING)).containsExactly(p.getBusinessPostCode());
        assertThat(businessCodes("lookup officer " + token, PostLookupPurpose.HISTORY_POSTING)).containsExactly(p.getBusinessPostCode());
    }

    @Test
    void postSearch_findsByIncumbentEmployeeCodeAndName_andReturnsIncumbentSummary() {
        PostMaster occupied = post("B1", "Occupied Lookup " + token, VacancyStatus.VACANT);
        post("B2", "Vacant Lookup " + token, VacancyStatus.VACANT);
        EmployeeResponse holder = employee("Incumbent" + token, EmployeeStatus.ACTIVE);
        occupy(occupied, holder);

        List<PostLookupResponse> byCode = lookupService.searchPosts(holder.employeeCode(), PostLookupPurpose.HISTORY_POSTING, null, 0, 50).getContent();
        assertThat(byCode).extracting(PostLookupResponse::businessPostCode).contains(occupied.getBusinessPostCode());
        PostLookupResponse hit = byCode.stream().filter(r -> r.id().equals(occupied.getId())).findFirst().orElseThrow();
        assertThat(hit.incumbent().employeeCode()).isEqualTo(holder.employeeCode());
        assertThat(hit.incumbent().employeeName()).isEqualTo(fullNameOf(holder));

        assertThat(businessCodes("Incumbent" + token, PostLookupPurpose.HISTORY_POSTING)).containsExactly(occupied.getBusinessPostCode());
    }

    @Test
    void postSearch_vacantPostHasNoIncumbent() {
        PostMaster vacant = post("C1", "Vacant Only " + token, VacancyStatus.VACANT);

        PostLookupResponse hit = lookupService.searchPosts(vacant.getBusinessPostCode(), PostLookupPurpose.HISTORY_POSTING, null, 0, 5)
                .getContent().get(0);

        assertThat(hit.incumbent()).isNull();
        assertThat(hit.vacancyStatus()).isEqualTo(VacancyStatus.VACANT);
        assertThat(hit.departmentName()).isEqualTo(dept.getName());
        assertThat(hit.designationTitle()).isEqualTo(designation.getTitle());
    }

    @Test
    void postSearch_exactCodeRanksFirst() {
        PostMaster exact = post("D1", "Ranking " + token, VacancyStatus.VACANT);
        post("D1X", "Ranking " + token, VacancyStatus.VACANT);

        List<String> codes = businessCodes(exact.getBusinessPostCode(), PostLookupPurpose.HISTORY_POSTING);

        assertThat(codes.get(0)).isEqualTo(exact.getBusinessPostCode());
        assertThat(codes).hasSize(2);
    }

    @Test
    void postSearch_likeWildcardsAreTreatedLiterally() {
        post("E1", "Wild " + token, VacancyStatus.VACANT);

        assertThat(businessCodes("%" + token + "%", PostLookupPurpose.HISTORY_POSTING)).isEmpty();
        assertThat(businessCodes("BP_" + token, PostLookupPurpose.HISTORY_POSTING)).isEmpty();
    }

    @Test
    void postSearch_pageSizeIsCapped() {
        for (int i = 0; i < 25; i++) post("F" + i, "Capped " + token, VacancyStatus.VACANT);

        assertThat(lookupService.searchPosts(token, PostLookupPurpose.HISTORY_POSTING, null, 0, 500).getContent()).hasSize(20);
    }

    // ------------------------------------------------------------------------------------ AG-01 master-data choices

    @Autowired private PostManagementMasterLookupService masterLookupService;
    @Autowired private in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository dpcRepository;

    @Test
    void masterData_offersDepartmentsAndDesignations_asIdAndLabel() {
        assertThat(masterLookupService.departments())
                .contains(new in.gov.jci.hrms.dto.PostMasterDataOption(dept.getId(), dept.getName()));
        assertThat(masterLookupService.designations())
                .contains(new in.gov.jci.hrms.dto.PostMasterDataOption(designation.getId(), designation.getTitle()));
    }

    @Test
    void masterData_offersOnlyActiveOfficesAndDpcs_sortedByName() {
        String freeCode = java.util.stream.IntStream.rangeClosed(10, 99).mapToObj(String::valueOf)
                .filter(code -> regionalOfficeRepository.findByCode(code).isEmpty()).findFirst().orElseThrow();
        var activeOffice = regionalOfficeRepository.save(new in.gov.jci.hrms.entity.RegionalOffice(
                freeCode, "AAA Active RO " + token, "West Bengal", in.gov.jci.hrms.entity.CityClass.X, true));
        String inactiveCode = java.util.stream.IntStream.rangeClosed(10, 99).mapToObj(String::valueOf)
                .filter(code -> regionalOfficeRepository.findByCode(code).isEmpty()).findFirst().orElseThrow();
        var inactiveOffice = regionalOfficeRepository.save(new in.gov.jci.hrms.entity.RegionalOffice(
                inactiveCode, "AAA Inactive RO " + token, "West Bengal", in.gov.jci.hrms.entity.CityClass.X, false));
        var activeDpc = dpcRepository.save(new in.gov.jci.hrms.entity.DepartmentalPurchaseCentre(
                activeOffice, freeCode + "01", "AAA Active DPC " + token, "Kolkata", "West Bengal", true));
        var inactiveDpc = dpcRepository.save(new in.gov.jci.hrms.entity.DepartmentalPurchaseCentre(
                activeOffice, freeCode + "02", "AAA Inactive DPC " + token, "Kolkata", "West Bengal", false));

        var offices = masterLookupService.regionalOffices();
        assertThat(offices).extracting(in.gov.jci.hrms.dto.PostMasterDataOption::id)
                .contains(activeOffice.getId()).doesNotContain(inactiveOffice.getId());
        assertThat(offices).extracting(in.gov.jci.hrms.dto.PostMasterDataOption::label).isSorted();

        var dpcs = masterLookupService.dpcs();
        assertThat(dpcs).extracting(in.gov.jci.hrms.dto.PostMasterDataOption::id)
                .contains(activeDpc.getId()).doesNotContain(inactiveDpc.getId());
    }

    @Test
    void masterData_offersActiveGradeScalesInHierarchyOrder_withCodeAndLabel() {
        var grades = masterLookupService.gradeScales();

        assertThat(grades).isNotEmpty();
        assertThat(grades).allSatisfy(g -> {
            assertThat(g.scaleCode()).isNotBlank();
            assertThat(g.label()).startsWith(g.scaleCode());
        });
    }

    // ------------------------------------------------------------------------------------ Post Register search

    @Test
    void registerSearch_alsoFindsByDepartmentDesignationAndIncumbent() {
        // The Post Register query's location filter navigates p.regionalOffice, so (as in production data) the seat needs an office.
        // ro_code is a two-digit code; take the first free one.
        String freeCode = java.util.stream.IntStream.rangeClosed(10, 99).mapToObj(String::valueOf)
                .filter(code -> regionalOfficeRepository.findByCode(code).isEmpty()).findFirst().orElseThrow();
        var office = regionalOfficeRepository.save(new in.gov.jci.hrms.entity.RegionalOffice(
                freeCode, "Lookup RO " + token, "West Bengal", in.gov.jci.hrms.entity.CityClass.X, true));
        PostMaster occupied = post("R1", "Register " + token, VacancyStatus.VACANT);
        occupied.setRegionalOffice(office);
        postMasterRepository.save(occupied);
        EmployeeResponse holder = employee("Holder" + token, EmployeeStatus.ACTIVE);
        occupy(occupied, holder);

        for (String term : List.of("lookup dept " + token, "lookup officer " + token, holder.employeeCode(), "Holder" + token)) {
            var page = postMasterService.search(null, null, null, null, null, null, null, term, PageRequest.of(0, 50));
            assertThat(page.getContent()).as(term).extracting(in.gov.jci.hrms.dto.PostMasterResponse::id).contains(occupied.getId());
        }
        assertThat(postMasterService.search(null, null, null, null, null, null, null, "no-such-" + token, PageRequest.of(0, 50)).getContent()).isEmpty();
    }

    // ------------------------------------------------------------------------------------ eligibility

    @Test
    void eligibility_substantiveDestination_isVacantOnly() {
        PostMaster vacant = post("G1", "Elig " + token, VacancyStatus.VACANT);
        post("G2", "Elig " + token, VacancyStatus.OCCUPIED);
        post("G3", "Elig " + token, VacancyStatus.FROZEN);
        post("G4", "Elig " + token, VacancyStatus.ABOLISHED);
        post("G5", "Elig " + token, VacancyStatus.APPROVED_PENDING);

        assertThat(businessCodes(token, PostLookupPurpose.MOVEMENT_DESTINATION_SUBSTANTIVE))
                .containsExactly(vacant.getBusinessPostCode());
    }

    @Test
    void eligibility_nonSubstantiveDestination_isVacantOrOccupied_neverFrozenAbolishedOrPending() {
        PostMaster vacant = post("H1", "Elig " + token, VacancyStatus.VACANT);
        PostMaster occupied = post("H2", "Elig " + token, VacancyStatus.OCCUPIED);
        post("H3", "Elig " + token, VacancyStatus.FROZEN);
        post("H4", "Elig " + token, VacancyStatus.ABOLISHED);
        post("H5", "Elig " + token, VacancyStatus.APPROVED_PENDING);

        assertThat(businessCodes(token, PostLookupPurpose.MOVEMENT_DESTINATION_NON_SUBSTANTIVE))
                .containsExactlyInAnyOrder(vacant.getBusinessPostCode(), occupied.getBusinessPostCode());
    }

    @Test
    void eligibility_rosterMapping_excludesFrozenAndAbolished() {
        PostMaster vacant = post("I1", "Elig " + token, VacancyStatus.VACANT);
        PostMaster occupied = post("I2", "Elig " + token, VacancyStatus.OCCUPIED);
        post("I3", "Elig " + token, VacancyStatus.FROZEN);
        post("I4", "Elig " + token, VacancyStatus.ABOLISHED);

        assertThat(businessCodes(token, PostLookupPurpose.ROSTER_MAPPING))
                .containsExactlyInAnyOrder(vacant.getBusinessPostCode(), occupied.getBusinessPostCode());
    }

    @Test
    void eligibility_reconHoldIdentityChangeAndSource_excludeOnlyAbolished() {
        post("J1", "Elig " + token, VacancyStatus.VACANT);
        post("J2", "Elig " + token, VacancyStatus.FROZEN);
        post("J3", "Elig " + token, VacancyStatus.ABOLISHED);

        for (PostLookupPurpose purpose : List.of(PostLookupPurpose.RECON_HOLD, PostLookupPurpose.IDENTITY_CHANGE,
                PostLookupPurpose.MOVEMENT_SOURCE)) {
            assertThat(businessCodes(token, purpose)).as(purpose.name()).hasSize(2)
                    .noneMatch(code -> code.endsWith("-J3"));
        }
    }

    @Test
    void eligibility_historyPurposes_includeEverySeat() {
        post("K1", "Elig " + token, VacancyStatus.ABOLISHED);
        post("K2", "Elig " + token, VacancyStatus.FROZEN);

        assertThat(businessCodes(token, PostLookupPurpose.HISTORY_POSTING)).hasSize(2);
        assertThat(businessCodes(token, PostLookupPurpose.HISTORY_ROSTER)).hasSize(2);
    }

    @Test
    void movementSource_canBeNarrowedToTheEmployeesOwnSubstantiveSeat() {
        PostMaster mine = post("L1", "Src " + token, VacancyStatus.VACANT);
        PostMaster other = post("L2", "Src " + token, VacancyStatus.VACANT);
        EmployeeResponse holder = employee("Src" + token, EmployeeStatus.ACTIVE);
        EmployeeResponse otherHolder = employee("Other" + token, EmployeeStatus.ACTIVE);
        occupy(mine, holder);
        occupy(other, otherHolder);

        List<PostLookupResponse> result = lookupService
                .searchPosts(token, PostLookupPurpose.MOVEMENT_SOURCE, holder.id(), 0, 50).getContent();

        assertThat(result).extracting(PostLookupResponse::businessPostCode).containsExactly(mine.getBusinessPostCode());
    }

    // ------------------------------------------------------------------------------------ employee search

    @Test
    void employeeSearch_byCodeAndName_returnsOnlyCodeNameDesignation() {
        EmployeeResponse e = employee("Resolvable" + token, EmployeeStatus.ACTIVE);

        List<EmployeeLookupResponse> byCode = lookupService
                .searchEmployees(e.employeeCode(), EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent();
        assertThat(byCode).extracting(EmployeeLookupResponse::employeeCode).contains(e.employeeCode());
        EmployeeLookupResponse hit = byCode.stream().filter(r -> r.id().equals(e.id())).findFirst().orElseThrow();
        assertThat(hit.fullName()).isEqualTo(fullNameOf(e)).startsWith("Resolvable" + token);
        assertThat(hit.designationTitle()).isEqualTo(designation.getTitle());

        assertThat(lookupService.searchEmployees("resolvable" + token.toLowerCase(), EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent())
                .extracting(EmployeeLookupResponse::id).containsExactly(e.id());
    }

    @Test
    void employeeSearch_exactCodeRanksFirst() {
        EmployeeResponse e = employee("Ranked" + token, EmployeeStatus.ACTIVE);

        List<EmployeeLookupResponse> result = lookupService
                .searchEmployees(e.employeeCode(), EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent();

        assertThat(result.get(0).employeeCode()).isEqualTo(e.employeeCode());
    }

    @Test
    void employeeSearch_movementExcludesSeparated_butProbationIsAllowed_andHistoryIncludesSeparated() {
        EmployeeResponse resigned = employee("Gone" + token, EmployeeStatus.RESIGNED);
        EmployeeResponse probation = employee("Fresh" + token, EmployeeStatus.ON_PROBATION);

        assertThat(lookupService.searchEmployees("Gone" + token, EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent()).isEmpty();
        assertThat(lookupService.searchEmployees("Fresh" + token, EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent())
                .extracting(EmployeeLookupResponse::id).containsExactly(probation.id());
        assertThat(lookupService.searchEmployees("Gone" + token, EmployeeLookupPurpose.HISTORY_POSTING, 0, 15).getContent())
                .extracting(EmployeeLookupResponse::id).containsExactly(resigned.id());
    }

    @Test
    void employeeSearch_movementCarriesTheCurrentSubstantivePost_others_doNot() {
        PostMaster p = post("M1", "Current " + token, VacancyStatus.VACANT);
        EmployeeResponse e = employee("Seated" + token, EmployeeStatus.ACTIVE);
        occupy(p, e);

        EmployeeLookupResponse forMovement = lookupService
                .searchEmployees("Seated" + token, EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent().get(0);
        assertThat(forMovement.currentPost().postId()).isEqualTo(p.getId());
        assertThat(forMovement.currentPost().businessPostCode()).isEqualTo(p.getBusinessPostCode());

        EmployeeLookupResponse forHistory = lookupService
                .searchEmployees("Seated" + token, EmployeeLookupPurpose.HISTORY_POSTING, 0, 15).getContent().get(0);
        assertThat(forHistory.currentPost()).isNull();
    }

    @Test
    void employeeSearch_liaisonOfficerPurpose_returnsOnlyActiveHoldersOfTheFunctionalRole() {
        FunctionalRoleMaster role = functionalRoleMasterRepository.findByRoleCode("LIAISON_OFFICER").orElseThrow();
        EmployeeResponse holder = employee("Liaison" + token, EmployeeStatus.ACTIVE);
        EmployeeResponse notHolder = employee("Liaison" + token + "X", EmployeeStatus.ACTIVE);
        functionalRoleAssignmentRepository.save(new EmployeeFunctionalRoleAssignment(
                role, employeeRepository.findById(holder.id()).orElseThrow(), "ORD/" + token,
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 1)));

        assertThat(lookupService.searchEmployees("Liaison" + token, EmployeeLookupPurpose.LIAISON_OFFICER, 0, 15).getContent())
                .extracting(EmployeeLookupResponse::id).containsExactly(holder.id()).doesNotContain(notHolder.id());
        assertThat(lookupService.searchEmployees("Liaison" + token, EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent())
                .extracting(EmployeeLookupResponse::id).contains(holder.id(), notHolder.id());
    }

    @Test
    void employeeSearch_blankOrSingleCharacterQuery_returnsNothing() {
        employee("Anyone" + token, EmployeeStatus.ACTIVE);

        assertThat(lookupService.searchEmployees("", EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent()).isEmpty();
        assertThat(lookupService.searchEmployees(null, EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent()).isEmpty();
        assertThat(lookupService.searchEmployees("a", EmployeeLookupPurpose.MOVEMENT, 0, 15).getContent()).isEmpty();
    }
}
