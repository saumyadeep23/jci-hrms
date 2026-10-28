package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.dto.SocialProfileRequest;
import in.gov.jci.hrms.dto.SocialProfileResponse;
import in.gov.jci.hrms.entity.CourseType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeePastServiceRecord;
import in.gov.jci.hrms.entity.EmployeeQualification;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PastServiceOrganizationType;
import in.gov.jci.hrms.entity.QualificationLevel;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.SocialCategory;
import in.gov.jci.hrms.exception.FieldValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.DisabilityTypeMasterRepository;
import in.gov.jci.hrms.repository.EmployeePastServiceRecordRepository;
import in.gov.jci.hrms.repository.EmployeeQualificationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V146 against the isolated per-suite Testcontainers PostgreSQL (never the shared jcihrms database): the new option values and constraints,
 * the DB-maintained full name with optional middle/last names, the four disability types, and the Disability/UDID/Double-TA behaviour end to
 * end - including that the UDID never reaches the audit trail. Every employee here is synthetic.
 */
@SpringBootTest
class EmployeeV146IT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 400_000));

    @Autowired private EmployeeService employeeService;
    @Autowired private EmployeeSocialProfileService socialProfileService;
    @Autowired private DoubleTaEligibilityService doubleTaEligibilityService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private DisabilityTypeMasterRepository disabilityTypeMasterRepository;
    @Autowired private EmployeeQualificationRepository qualificationRepository;
    @Autowired private EmployeePastServiceRecordRepository pastServiceRecordRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ApplicationUserRepository applicationUserRepository;
    @Autowired private UserRoleAssignmentRepository userRoleAssignmentRepository;

    private Department dept;
    private Designation designation;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("V146" + n, "V146 Dept " + n));
        designation = designationRepository.save(new Designation("V146 Officer " + n));
    }

    private EmployeeResponse employee(String first, String middle, String last, Gender gender, MaritalStatus marital) {
        int n = SEQ.incrementAndGet();
        String pan = "QW" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + (char) ('A' + (n / 676) % 26)
                + String.format("%04d", 1000 + n % 9000) + "K";
        return employeeService.create(new EmployeeRequest(
                Salutation.MR, first, middle, last, gender, LocalDate.of(1992, 2, 2), marital, null, "Indian", null, pan, null, null, null,
                "v146." + n + "." + System.nanoTime() + "@example.com", null,
                "9" + String.format("%09d", System.nanoTime() % 1_000_000_000L), null,
                LocalDate.of(2024, 1, 1), dept.getId(), designation.getId(),
                null, null, null, EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null));
    }

    /** Office-access scope enforcement: EmployeeService.list() now resolves scope from a real
     * authenticated principal - grants HR_ADMIN at ALL_JCI scope (same as SalaryRegisterSecurityIT's
     * grantRole pattern) so this directory-search test keeps exercising the search behaviour it
     * actually tests, unaffected by scope. */
    private JwtAuthenticationToken allJciAuthenticationFor(Long employeeId) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow();
        ApplicationUser user = applicationUserRepository.save(new ApplicationUser(employee, "v146-admin-" + employeeId + "@example.com"));
        userRoleAssignmentRepository.save(new UserRoleAssignment(user, "HR_ADMIN", ScopeType.ALL_JCI, null, null));
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("v146-admin-" + employeeId)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600))
                .claim("employee_id", String.valueOf(employeeId)).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN")));
    }

    private String fullNameInDb(Long employeeId) {
        return jdbc.queryForObject("select full_name from employees where id = ?", String.class, employeeId);
    }

    private SocialProfileRequest disability(String typeCode, DisabilityBand band, String udid) {
        Long typeId = disabilityTypeMasterRepository.findByCode(typeCode).orElseThrow().getId();
        return new SocialProfileRequest(SocialCategory.GEN, null, true, null, typeId, null, false, false, band, udid);
    }

    private static String udid() {
        return "ZZ" + String.format("%016d", SEQ.incrementAndGet());
    }

    // ---------------------------------------------------------------- gender, marital status

    @Test
    void transgenderAndLegallySeparated_persistAndReadBack() {
        EmployeeResponse created = employee("Asha", null, "Rao", Gender.TRANSGENDER, MaritalStatus.LEGALLY_SEPARATED);

        EmployeeResponse loaded = employeeService.getById(created.id());
        assertThat(loaded.gender()).isEqualTo(Gender.TRANSGENDER);
        assertThat(loaded.maritalStatus()).isEqualTo(MaritalStatus.LEGALLY_SEPARATED);
        assertThat(jdbc.queryForObject("select gender || '/' || marital_status from employees where id = ?", String.class, created.id()))
                .isEqualTo("TRANSGENDER/LEGALLY_SEPARATED");
    }

    @Test
    void existingGenderAndMaritalValuesAreStillAccepted() {
        for (Gender g : List.of(Gender.MALE, Gender.FEMALE, Gender.OTHER, Gender.PREFER_NOT_TO_SAY)) {
            assertThat(employeeService.getById(employee("Val", null, "Ok", g, MaritalStatus.MARRIED).id()).gender()).isEqualTo(g);
        }
        for (MaritalStatus m : List.of(MaritalStatus.SINGLE, MaritalStatus.MARRIED, MaritalStatus.WIDOWED, MaritalStatus.DIVORCED, MaritalStatus.OTHER)) {
            assertThat(employeeService.getById(employee("Val", null, "Ok", Gender.MALE, m).id()).maritalStatus()).isEqualTo(m);
        }
    }

    @Test
    void dependentsGenderCheckAlsoPermitsTransgender_withoutAnyUiChange() {
        assertThat(jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint where conname = 'ck_employee_dependents_gender'", String.class))
                .contains("TRANSGENDER").contains("PREFER_NOT_TO_SAY");
    }

    // ---------------------------------------------------------------- optional names and the maintained full name

    @Test
    void fullName_isMaintainedForOptionalMiddleAndLastNames_andMatchesTheOldFormulaWhenAllPartsExist() {
        EmployeeResponse onlyFirst = employee("Asha", null, null, Gender.FEMALE, MaritalStatus.SINGLE);
        EmployeeResponse all = employee("Asha", "Kumar", "Rao", Gender.FEMALE, MaritalStatus.SINGLE);
        EmployeeResponse noMiddle = employee("Asha", "  ", "Rao", Gender.FEMALE, MaritalStatus.SINGLE);
        EmployeeResponse noLast = employee("Asha", "Kumar", "", Gender.FEMALE, MaritalStatus.SINGLE);

        assertThat(fullNameInDb(onlyFirst.id())).isEqualTo("Asha");
        assertThat(fullNameInDb(all.id())).isEqualTo("Asha Kumar Rao");     // identical to first || ' ' || middle || ' ' || last
        assertThat(fullNameInDb(noMiddle.id())).isEqualTo("Asha Rao");
        assertThat(fullNameInDb(noLast.id())).isEqualTo("Asha Kumar");
        assertThat(jdbc.queryForObject("select last_name is null from employees where id = ?", Boolean.class, onlyFirst.id())).isTrue();
        assertThat(employeeService.getById(onlyFirst.id()).lastName()).isNull();
    }

    @Test
    void fullName_followsEdits_includingClearingTheLastName() {
        EmployeeResponse created = employee("Asha", null, "Rao", Gender.FEMALE, MaritalStatus.SINGLE);
        assertThat(fullNameInDb(created.id())).isEqualTo("Asha Rao");

        employeeService.update(created.id(), requestFrom(employeeService.getById(created.id()), "Asha", "Kumar", "Rao"));
        assertThat(fullNameInDb(created.id())).isEqualTo("Asha Kumar Rao");

        employeeService.update(created.id(), requestFrom(employeeService.getById(created.id()), "Asha", "Kumar", null));
        assertThat(fullNameInDb(created.id())).isEqualTo("Asha Kumar");
    }

    @Test
    void directoryNameSearch_stillFindsEmployeesByFullName() {
        EmployeeResponse created = employee("Searchable" + letters(SEQ.incrementAndGet()), "Middle", null, Gender.MALE, MaritalStatus.SINGLE);
        String name = fullNameInDb(created.id());

        assertThat(employeeService.list(name, null, null, null, null, "ALL", org.springframework.data.domain.PageRequest.of(0, 10),
                        allJciAuthenticationFor(created.id())).getContent())
                .extracting(EmployeeResponse::id).contains(created.id());
    }

    private static String letters(int n) {
        StringBuilder sb = new StringBuilder();
        do { sb.append((char) ('a' + n % 26)); n /= 26; } while (n > 0);
        return sb.toString();
    }

    private EmployeeRequest requestFrom(EmployeeResponse e, String first, String middle, String last) {
        return new EmployeeRequest(e.salutation(), first, middle, last, e.gender(), e.dateOfBirth(), e.maritalStatus(), e.bloodGroup(), e.nationality(),
                null, e.panNumber(), null, null, null, e.personalEmail(), null, e.phone(), null, e.dateOfJoining(), e.departmentId(), e.designationId(),
                null, null, null, e.status(), false, null, null, null, null, null, null, null, null, null, null, null);
    }

    // ---------------------------------------------------------------- qualifications, past service

    @Test
    void qualification_caCmaCs_andCourseTypePrivate_persist_andHistoricalValuesAreUntouched() {
        Employee owner = employeeRepository.findById(employee("Qual", null, "Test", Gender.MALE, MaritalStatus.SINGLE).id()).orElseThrow();
        EmployeeQualification ca = new EmployeeQualification(owner, QualificationLevel.CA_CMA_CS, "Chartered Accountant", "ICAI", 2015);
        ca.setCourseType(CourseType.PRIVATE);
        qualificationRepository.save(ca);
        EmployeeQualification legacy = new EmployeeQualification(owner, QualificationLevel.GRADUATION, "B.Com", "Delhi University", 2010);
        legacy.setCourseType(CourseType.FULL_TIME);
        qualificationRepository.save(legacy);

        assertThat(jdbc.queryForList("select qualification_level || '/' || course_type from employee_qualifications where employee_id = ? order by id", String.class, owner.getId()))
                .containsExactly("CA_CMA_CS/PRIVATE", "GRADUATION/FULL_TIME");
        assertThat(qualificationRepository.findAll().stream().filter(q -> q.getEmployee().getId().equals(owner.getId())).map(EmployeeQualification::getQualificationLevel))
                .containsExactlyInAnyOrder(QualificationLevel.CA_CMA_CS, QualificationLevel.GRADUATION);
    }

    @Test
    void pastService_psbAndPsi_persist_andTheIncomingTransferCheckSharesTheSameValues() {
        Employee owner = employeeRepository.findById(employee("Past", null, "Service", Gender.MALE, MaritalStatus.SINGLE).id()).orElseThrow();
        pastServiceRecordRepository.save(new EmployeePastServiceRecord(owner, "State Bank of India", PastServiceOrganizationType.PSB, "Clerk",
                LocalDate.of(2010, 1, 1), LocalDate.of(2014, 1, 1)));
        pastServiceRecordRepository.save(new EmployeePastServiceRecord(owner, "LIC", PastServiceOrganizationType.PSI, "Assistant",
                LocalDate.of(2014, 2, 1), LocalDate.of(2018, 1, 1)));
        pastServiceRecordRepository.save(new EmployeePastServiceRecord(owner, "TCS", PastServiceOrganizationType.PRIVATE_SECTOR, "Engineer",
                LocalDate.of(2018, 2, 1), LocalDate.of(2020, 1, 1)));

        assertThat(jdbc.queryForList("select organization_type from employee_past_service_records where employee_id = ? order by from_date", String.class, owner.getId()))
                .containsExactly("PSB", "PSI", "PRIVATE_SECTOR");
        assertThat(jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint where conname = 'ck_incoming_transfer_source_org_type'", String.class))
                .contains("PSB").contains("PSI");
    }

    // ---------------------------------------------------------------- disability master

    @Test
    void disabilityTypes_theFourApprovedOnesAreTheOnlyActiveOnes_inDisplayOrder() {
        List<DisabilityTypeMaster> active = disabilityTypeMasterRepository.findByActiveTrueOrderByIdAsc();

        assertThat(active).extracting(DisabilityTypeMaster::getCode).containsExactly("VH", "HH", "OH", "MH");
        assertThat(active).extracting(DisabilityTypeMaster::getLabel).containsExactly(
                "Visually Handicapped (VH)", "Hearing Handicapped (HH)", "Orthopedically Handicapped (OH)", "Multiple Handicapped (MH)");
    }

    @Test
    void retiredDisabilityTypes_areKeptNotDeleted_withSuggestedMappingsOnlyWhereUnambiguous() {
        List<DisabilityTypeMaster> all = disabilityTypeMasterRepository.findAll();

        assertThat(all).extracting(DisabilityTypeMaster::getCode).contains("LOCOMOTOR_MOBILITY", "VISUAL_IMPAIRMENT", "HEARING_IMPAIRMENT",
                "SPEECH_LANGUAGE", "INTELLECTUAL_COGNITIVE", "MENTAL_ILLNESS_PSYCHIATRIC", "MULTIPLE_DISABILITIES");
        assertThat(all.stream().filter(t -> !List.of("VH", "HH", "OH", "MH").contains(t.getCode()))).allMatch(t -> !t.isActive());
        assertThat(codeToSuggestion("VISUAL_IMPAIRMENT")).isEqualTo("VH");
        assertThat(codeToSuggestion("HEARING_IMPAIRMENT")).isEqualTo("HH");
        assertThat(codeToSuggestion("MULTIPLE_DISABILITIES")).isEqualTo("MH");
        for (String hrReview : List.of("LOCOMOTOR_MOBILITY", "SPEECH_LANGUAGE", "INTELLECTUAL_COGNITIVE", "MENTAL_ILLNESS_PSYCHIATRIC")) {
            assertThat(codeToSuggestion(hrReview)).as(hrReview + " stays for HR review").isNull();
        }
    }

    private String codeToSuggestion(String code) {
        return disabilityTypeMasterRepository.findByCode(code).orElseThrow().getSupersededByCode();
    }

    // ---------------------------------------------------------------- disability / UDID end to end

    @Test
    void upsert_storesUppercaseUdidBandAndType_andDoubleTaEligibilityFollowsTheBand() {
        EmployeeResponse atLeast40 = employee("Dis", null, "One", Gender.MALE, MaritalStatus.SINGLE);
        EmployeeResponse below40 = employee("Dis", null, "Two", Gender.MALE, MaritalStatus.SINGLE);
        String u = udid();

        SocialProfileResponse saved = socialProfileService.upsert(atLeast40.id(), disability("OH", DisabilityBand.AT_LEAST_40, u.toLowerCase()));
        socialProfileService.upsert(below40.id(), disability("VH", DisabilityBand.BELOW_40, udid()));

        assertThat(saved.udid()).isEqualTo(u);
        assertThat(jdbc.queryForObject("select udid || '/' || disability_percentage_band from employee_social_profiles where employee_id = ?", String.class, atLeast40.id()))
                .isEqualTo(u + "/AT_LEAST_40");
        assertThat(doubleTaEligibilityService.isEligible(atLeast40.id())).isTrue();
        assertThat(doubleTaEligibilityService.isEligible(below40.id())).isFalse();
        assertThatThrownBy(() -> doubleTaEligibilityService.assertEligible(below40.id())).hasMessageContaining("below 40%");
    }

    @Test
    void upsert_udidMustBeUnique_acrossEmployees() {
        EmployeeResponse first = employee("Dup", null, "One", Gender.MALE, MaritalStatus.SINGLE);
        EmployeeResponse second = employee("Dup", null, "Two", Gender.MALE, MaritalStatus.SINGLE);
        String u = udid();
        socialProfileService.upsert(first.id(), disability("VH", DisabilityBand.BELOW_40, u));

        assertThatThrownBy(() -> socialProfileService.upsert(second.id(), disability("HH", DisabilityBand.BELOW_40, u)))
                .isInstanceOf(FieldValidationException.class).hasMessage("udid: This UDID is already recorded for another employee.");
        // re-saving the same employee's own UDID is fine
        socialProfileService.upsert(first.id(), disability("VH", DisabilityBand.AT_LEAST_40, u));
    }

    @Test
    void upsert_rejectsARetiredTypeForANewSelection() {
        EmployeeResponse e = employee("Ret", null, "Ired", Gender.MALE, MaritalStatus.SINGLE);
        Long retiredId = disabilityTypeMasterRepository.findByCode("HEARING_IMPAIRMENT").orElseThrow().getId();

        assertThatThrownBy(() -> socialProfileService.upsert(e.id(),
                new SocialProfileRequest(SocialCategory.GEN, null, true, null, retiredId, null, false, false, DisabilityBand.BELOW_40, udid())))
                .isInstanceOf(FieldValidationException.class).hasMessageContaining("retired");
    }

    @Test
    void legacyRecord_withAnExistingRetiredTypeAndPercentage_isPreserved_andKeepsWorkingUntilHrConfirms() {
        EmployeeResponse e = employee("Leg", null, "Acy", Gender.MALE, MaritalStatus.SINGLE);
        Long retiredId = disabilityTypeMasterRepository.findByCode("HEARING_IMPAIRMENT").orElseThrow().getId();
        // a record as it looked before V146: retired type + certified percentage, no band, no UDID
        jdbc.update("insert into employee_social_profiles (employee_id, social_category, is_pwbd, disability_type_id, disability_percentage) values (?, 'GEN', true, ?, 55)", e.id(), retiredId);

        SocialProfileResponse response = socialProfileService.getByEmployee(e.id());
        assertThat(response.disabilityTypeCode()).isEqualTo("HEARING_IMPAIRMENT");
        assertThat(response.disabilityTypeActive()).isFalse();
        assertThat(response.suggestedDisabilityTypeCode()).isEqualTo("HH");
        assertThat(response.disabilityBand()).isEqualTo(DisabilityBand.AT_LEAST_40);
        assertThat(response.doubleTaEligible()).isTrue();
        assertThat(response.udidMissing()).isTrue();

        // an unrelated Edit Employee save (same type, derived band, no UDID yet) works and rewrites nothing that was recorded
        socialProfileService.upsert(e.id(), new SocialProfileRequest(SocialCategory.OBC_NCL, null, true, null, retiredId, null, false, false, DisabilityBand.AT_LEAST_40, null));
        assertThat(jdbc.queryForObject("select d.code || '/' || s.disability_percentage from employee_social_profiles s join disability_type_master d on d.id = s.disability_type_id where s.employee_id = ?", String.class, e.id()))
                .isEqualTo("HEARING_IMPAIRMENT/55.00");

        // HR confirms the suggested mapping: now a UDID is required, and the certified percentage is still untouched
        Long hhId = disabilityTypeMasterRepository.findByCode("HH").orElseThrow().getId();
        assertThatThrownBy(() -> socialProfileService.upsert(e.id(), new SocialProfileRequest(SocialCategory.OBC_NCL, null, true, null, hhId, null, false, false, DisabilityBand.AT_LEAST_40, null)))
                .isInstanceOf(FieldValidationException.class).hasMessageContaining("UDID is required");
        socialProfileService.upsert(e.id(), new SocialProfileRequest(SocialCategory.OBC_NCL, null, true, null, hhId, null, false, false, DisabilityBand.AT_LEAST_40, udid()));
        assertThat(jdbc.queryForObject("select disability_percentage from employee_social_profiles where employee_id = ?", BigDecimal.class, e.id())).isEqualByComparingTo("55");
    }

    @Test
    void selfServiceApproval_derivesAndStoresTheBandFromTheCertifiedPercentage() {
        EmployeeResponse e = employee("Self", null, "Serve", Gender.FEMALE, MaritalStatus.SINGLE);
        Long hhId = disabilityTypeMasterRepository.findByCode("HH").orElseThrow().getId();

        for (String[] c : new String[][] {{"0", "BELOW_40"}, {"1", "BELOW_40"}, {"39", "BELOW_40"}, {"40", "AT_LEAST_40"}, {"100", "AT_LEAST_40"}}) {
            socialProfileService.applyDisabilityParticulars(e.id(), true, hhId, new BigDecimal(c[0]));
            assertThat(jdbc.queryForObject("select disability_percentage_band from employee_social_profiles where employee_id = ?", String.class, e.id()))
                    .as(c[0] + "%").isEqualTo(c[1]);
            assertThat(doubleTaEligibilityService.isEligible(e.id())).as(c[0] + "%").isEqualTo(c[1].equals("AT_LEAST_40"));
        }
    }

    // ---------------------------------------------------------------- database constraints

    @Test
    void databaseRejectsMalformedUdid_wrongBand_andBandOrUdidWithoutADeclaredDisability() {
        EmployeeResponse e = employee("Con", null, "Straint", Gender.MALE, MaritalStatus.SINGLE);
        socialProfileService.upsert(e.id(), disability("VH", DisabilityBand.BELOW_40, udid()));

        assertThatThrownBy(() -> jdbc.update("update employee_social_profiles set udid = 'ab1234567890123456' where employee_id = ?", e.id()))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_esp_udid_format");
        assertThatThrownBy(() -> jdbc.update("update employee_social_profiles set udid = 'AB12345678901234567' where employee_id = ?", e.id()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update employee_social_profiles set disability_percentage_band = 'HALF' where employee_id = ?", e.id()))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_esp_disability_percentage_band");
        assertThatThrownBy(() -> jdbc.update("update employee_social_profiles set is_pwbd = false where employee_id = ?", e.id()))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_esp_band_and_udid_require_pwbd");
    }

    // ---------------------------------------------------------------- UDID never reaches the audit trail

    @Test
    void theUdidIsNeverWrittenToTheAuditTrail_butAChangeIsStillAuditable() {
        EmployeeResponse e = employee("Aud", null, "It", Gender.MALE, MaritalStatus.SINGLE);
        String first = udid(), second = udid();

        socialProfileService.upsert(e.id(), disability("MH", DisabilityBand.AT_LEAST_40, first));
        socialProfileService.upsert(e.id(), disability("MH", DisabilityBand.AT_LEAST_40, second));

        Long leaks = jdbc.queryForObject("select count(*) from audit_logs where entity_name = 'EmployeeSocialProfile' "
                + "and (coalesce(before_state::text, '') || coalesce(after_state::text, '')) like ?", Long.class, "%" + first + "%");
        Long leaks2 = jdbc.queryForObject("select count(*) from audit_logs where entity_name = 'EmployeeSocialProfile' "
                + "and (coalesce(before_state::text, '') || coalesce(after_state::text, '')) like ?", Long.class, "%" + second + "%");
        assertThat(leaks).isZero();
        assertThat(leaks2).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_name = 'EmployeeSocialProfile' and after_state::text like ?", Long.class,
                "%" + UdidSupport.fingerprint(second) + "%")).isPositive();
    }
}
