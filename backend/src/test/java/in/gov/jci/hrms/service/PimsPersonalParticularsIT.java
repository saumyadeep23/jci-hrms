package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.AuditLog;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.LanguageMaster;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MinorityClassification;
import in.gov.jci.hrms.entity.ReligionMaster;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.exception.DuplicateEmployeeException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.AuditLogRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LanguageMasterRepository;
import in.gov.jci.hrms.repository.ReligionMasterRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PIMS Personal Particulars enhancement (V126) on the isolated per-suite
 * Testcontainers PostgreSQL (see IsolatedPostgres/IsolatedDatabaseEnvironmentPostProcessor -
 * every @SpringBootTest in this suite already runs against its own disposable
 * database, never the shared jcihrms one). Every employee here is synthetic;
 * none reference Employee 2801 or any genuine data.
 * Covers R01-R10 (Religion -> derived National Minority Classification), H01/H02/H03/H06/H07
 * (Height persistence/round-trip - H04/H05 range rejection is a Bean Validation concern, covered
 * by EmployeeRequestValidationTest, and re-verified at the DB CHECK-constraint level by
 * CleanDatabaseBootstrapIT's V125->V126 upgrade test), SB01/SB02/SB03/SB04/SB06/SB07
 * (Service Book Number - SB05 self-edit denial is covered by EmployeeControllerTest),
 * ML01/ML03/ML04/ML05/ML06 (Mother Language - ML02 is covered by LanguageMasterControllerTest),
 * PM01/PM02/PM03/PM05/PM06/PM07 (Personal Mark of Identification - PM04 is a Bean Validation
 * concern, covered by EmployeeRequestValidationTest).
 */
@SpringBootTest
class PimsPersonalParticularsIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));

    @Autowired private EmployeeService employeeService;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private ReligionMasterRepository religionMasterRepository;
    @Autowired private LanguageMasterRepository languageMasterRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private ApplicationUserRepository applicationUserRepository;
    @Autowired private UserRoleAssignmentRepository userRoleAssignmentRepository;

    private Department dept;
    private Designation designation;

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("PIMS" + seq, "PIMS Dept " + seq));
        designation = designationRepository.save(new Designation("PIMS Officer " + seq));
    }

    /** Office-access scope enforcement: EmployeeService.list() now resolves scope from a real
     * authenticated principal - grants HR_ADMIN at ALL_JCI scope (same as SalaryRegisterSecurityIT's
     * grantRole pattern) so this masking test keeps exercising the masking behaviour it actually
     * tests, unaffected by scope. */
    private JwtAuthenticationToken allJciAuthenticationFor(Long employeeId) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow();
        ApplicationUser user = applicationUserRepository.save(new ApplicationUser(employee, "pims-admin-" + employeeId + "@example.com"));
        userRoleAssignmentRepository.save(new UserRoleAssignment(user, "HR_ADMIN", ScopeType.ALL_JCI, null, null));
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("pims-admin-" + employeeId)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600))
                .claim("employee_id", String.valueOf(employeeId)).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN")));
    }

    private Long religionId(String code) {
        return religionMasterRepository.findByActiveTrueOrderByLabelAsc().stream()
                .filter(r -> r.getCode().equals(code)).findFirst()
                .map(ReligionMaster::getId).orElseThrow();
    }

    private Long languageId(String code) {
        return languageMasterRepository.findByActiveTrueOrderByLabelAsc().stream()
                .filter(l -> l.getCode().equals(code)).findFirst()
                .map(LanguageMaster::getId).orElseThrow();
    }

    private EmployeeRequest request(String prefix, Long religionId, Integer heightFeet, Integer heightInches,
                                     Integer serviceBookNumber, Long motherLanguageId, String personalMark) {
        int n = SEQ.incrementAndGet();
        String pan = "QW" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + (char) ('A' + (n / 676) % 26)
                + String.format("%04d", 1000 + n % 9000) + "K";
        return new EmployeeRequest(
                Salutation.MR, prefix + "First" + n, null, prefix + "Last" + n, Gender.MALE,
                LocalDate.of(1992, 2, 2), MaritalStatus.SINGLE, null, "Indian", null, pan, null, null, null,
                prefix.toLowerCase() + n + "." + System.nanoTime() + "@example.com", null,
                "9" + String.format("%09d", System.nanoTime() % 1_000_000_000L), null,
                LocalDate.of(2024, 1, 1), dept.getId(), designation.getId(),
                null, null, null, EmployeeStatus.ACTIVE, false, null, null, null, null, null,
                religionId, heightFeet, heightInches, serviceBookNumber, motherLanguageId, personalMark);
    }

    // ---- R01-R10: Religion -> derived National Minority Classification ----------------------------------

    private void assertMinority(String religionCode, MinorityClassification expected) {
        Long id = religionId(religionCode);
        EmployeeResponse created = employeeService.create(request("R" + religionCode, id, null, null, null, null, null));
        assertThat(created.religionId()).isEqualTo(id);
        assertThat(created.nationalMinorityClassification()).as(religionCode).isEqualTo(expected);
        assertThat(employeeService.getById(created.id()).nationalMinorityClassification()).isEqualTo(expected);
    }

    @Test void r01_muslim_isMinority() { assertMinority("MUSLIM", MinorityClassification.MINORITY); }
    @Test void r02_christian_isMinority() { assertMinority("CHRISTIAN", MinorityClassification.MINORITY); }
    @Test void r03_sikh_isMinority() { assertMinority("SIKH", MinorityClassification.MINORITY); }
    @Test void r04_buddhist_isMinority() { assertMinority("BUDDHIST", MinorityClassification.MINORITY); }
    @Test void r05_parsiZoroastrian_isMinority() { assertMinority("PARSI_ZOROASTRIAN", MinorityClassification.MINORITY); }
    @Test void r06_jain_isMinority() { assertMinority("JAIN", MinorityClassification.MINORITY); }
    @Test void r07_hindu_isNonMinority() { assertMinority("HINDU", MinorityClassification.NON_MINORITY); }
    @Test void r08_other_isNotDeterminable() { assertMinority("OTHER", MinorityClassification.NOT_DETERMINABLE); }
    @Test void r09_undisclosed_isNotDeterminable() { assertMinority("UNDISCLOSED", MinorityClassification.NOT_DETERMINABLE); }

    @Test void r10_nullReligion_isNotDeterminable_neverNonMinority() {
        EmployeeResponse created = employeeService.create(request("R10", null, null, null, null, null, null));
        assertThat(created.religionId()).isNull();
        assertThat(created.nationalMinorityClassification()).isEqualTo(MinorityClassification.NOT_DETERMINABLE);
    }

    // ---- Height ------------------------------------------------------------------------------------------

    @Test void h01_validFeetInches_stored() {
        EmployeeResponse created = employeeService.create(request("H01", null, 5, 8, null, null, null));
        assertThat(created.heightFeet()).isEqualTo(5);
        assertThat(created.heightInches()).isEqualTo(8);
    }

    @Test void h02_inchesZero_accepted() {
        EmployeeResponse created = employeeService.create(request("H02", null, 5, 0, null, null, null));
        assertThat(created.heightInches()).isZero();
    }

    @Test void h03_inchesEleven_accepted() {
        EmployeeResponse created = employeeService.create(request("H03", null, 5, 11, null, null, null));
        assertThat(created.heightInches()).isEqualTo(11);
    }

    @Test void h06_nullLegacyHeight_supported() {
        EmployeeResponse created = employeeService.create(request("H06", null, null, null, null, null, null));
        assertThat(created.heightFeet()).isNull();
        assertThat(created.heightInches()).isNull();
    }

    @Test void h07_updateRoundTrip_preservesValue() {
        EmployeeResponse created = employeeService.create(request("H07", null, 5, 8, null, null, null));
        EmployeeRequest updated = withHeight(created, 6, 2);
        employeeService.update(created.id(), updated);
        EmployeeResponse fetched = employeeService.getById(created.id());
        assertThat(fetched.heightFeet()).isEqualTo(6);
        assertThat(fetched.heightInches()).isEqualTo(2);
    }

    // ---- Service Book Number ------------------------------------------------------------------------------

    @Test void sb01_validInteger_stored_employeeCodeAndCpfAcNoUnaffected() {
        int sbn = 100000 + SEQ.incrementAndGet();
        EmployeeResponse created = employeeService.create(request("SB01", null, null, null, sbn, null, null));
        assertThat(created.serviceBookNumber()).isEqualTo(sbn);
        assertThat(created.employeeCode()).isNotBlank();
        assertThat(created.cpfAcNo()).isNotBlank();
    }

    @Test void sb02_duplicate_rejectedByDatabase() {
        int sbn = 200000 + SEQ.incrementAndGet();
        employeeService.create(request("SB02A", null, null, null, sbn, null, null));
        assertThatThrownBy(() -> employeeService.create(request("SB02B", null, null, null, sbn, null, null)))
                .isInstanceOf(DuplicateEmployeeException.class);
    }

    @Test void sb03_nullLegacyValue_supported() {
        EmployeeResponse created = employeeService.create(request("SB03", null, null, null, null, null, null));
        assertThat(created.serviceBookNumber()).isNull();
    }

    @Test void sb04_historicalNumberUpdate_audited() {
        EmployeeResponse created = employeeService.create(request("SB04", null, null, null, null, null, null));
        int sbn = 300000 + SEQ.incrementAndGet();
        employeeService.update(created.id(), withServiceBookNumber(created, sbn));

        List<AuditLog> trail = auditLogRepository.findByEntityNameAndEntityIdOrderByCreatedAtAsc("Employee", created.id());
        assertThat(trail).extracting(AuditLog::getAction).contains(AuditAction.UPDATE);
        AuditLog update = trail.get(trail.size() - 1);
        assertThat(update.getBeforeState()).contains("\"serviceBookNumber\": null");
        assertThat(update.getAfterState()).contains("\"serviceBookNumber\": " + sbn);
    }

    // ---- Mother Language -----------------------------------------------------------------------------------

    @Test void ml01_masterContainsApproved22Values() {
        List<String> codes = languageMasterRepository.findByActiveTrueOrderByLabelAsc().stream().map(LanguageMaster::getCode).toList();
        assertThat(codes).hasSize(22).containsExactlyInAnyOrder(
                "ASSAMESE", "BENGALI", "BODO", "DOGRI", "GUJARATI", "HINDI", "KANNADA", "KASHMIRI", "KONKANI",
                "MAITHILI", "MALAYALAM", "MANIPURI", "MARATHI", "NEPALI", "ODIA", "PUNJABI", "SANSKRIT",
                "SANTHALI", "SINDHI", "TAMIL", "TELUGU", "URDU");
    }

    @Test void ml03_validLanguage_saved() {
        Long bengali = languageId("BENGALI");
        EmployeeResponse created = employeeService.create(request("ML03", null, null, null, null, bengali, null));
        assertThat(created.motherLanguageId()).isEqualTo(bengali);
        assertThat(created.motherLanguageLabel()).isEqualTo("Bengali");
    }

    @Test void ml04_invalidId_rejected() {
        assertThatThrownBy(() -> employeeService.create(request("ML04", null, null, null, null, 999_999_999L, null)))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test void ml05_nullLegacyValue_supported() {
        EmployeeResponse created = employeeService.create(request("ML05", null, null, null, null, null, null));
        assertThat(created.motherLanguageId()).isNull();
    }

    @Test void ml06_noInferenceFromReligionOrOtherFields() {
        // A religion is set, but motherLanguageId is deliberately left null - it must stay null, never
        // auto-derived from religion/state/address (Spec Section 17/22 ML06).
        EmployeeResponse created = employeeService.create(request("ML06", religionId("HINDU"), null, null, null, null, null));
        assertThat(created.motherLanguageId()).isNull();
    }

    // ---- Personal Mark of Identification --------------------------------------------------------------------

    @Test void pm01_validText_saved() {
        EmployeeResponse created = employeeService.create(request("PM01", null, null, null, null, null, "Mole on left cheek"));
        assertThat(created.personalMarkOfIdentification()).isEqualTo("Mole on left cheek");
    }

    @Test void pm02_null_supported() {
        EmployeeResponse created = employeeService.create(request("PM02", null, null, null, null, null, null));
        assertThat(created.personalMarkOfIdentification()).isNull();
    }

    @Test void pm03_blank_normalizedToNull() {
        EmployeeResponse created = employeeService.create(request("PM03", null, null, null, null, null, "    "));
        assertThat(created.personalMarkOfIdentification()).isNull();
    }

    @Test void pm05_punctuation_supported() {
        String mark = "Scar (2cm) on right forearm - noted 2019.";
        EmployeeResponse created = employeeService.create(request("PM05", null, null, null, null, null, mark));
        assertThat(created.personalMarkOfIdentification()).isEqualTo(mark);
    }

    @Test void pm06_mutation_audited() {
        EmployeeResponse created = employeeService.create(request("PM06", null, null, null, null, null, null));
        employeeService.update(created.id(), withPersonalMark(created, "Scar on right forearm"));

        List<AuditLog> trail = auditLogRepository.findByEntityNameAndEntityIdOrderByCreatedAtAsc("Employee", created.id());
        AuditLog update = trail.get(trail.size() - 1);
        assertThat(update.getAfterState()).contains("Scar on right forearm");
    }

    @Test void pm07_broadListDoesNotLeakRestrictedParticulars() {
        EmployeeResponse created = employeeService.create(request("PM07", religionId("MUSLIM"), 5, 9, 400000 + SEQ.incrementAndGet(),
                languageId("TAMIL"), "Mole on right hand"));

        EmployeeResponse detail = employeeService.getById(created.id());
        assertThat(detail.personalMarkOfIdentification()).isNotNull();
        assertThat(detail.religionId()).isNotNull();
        assertThat(detail.nationalMinorityClassification()).isEqualTo(MinorityClassification.MINORITY);
        assertThat(detail.heightFeet()).isNotNull();
        assertThat(detail.serviceBookNumber()).isNotNull();
        assertThat(detail.motherLanguageId()).isNotNull();

        EmployeeResponse listRow = employeeService.list(null, null, null, dept.getId(), null, null, PageRequest.of(0, 50),
                        allJciAuthenticationFor(created.id()))
                .getContent().stream().filter(r -> r.id().equals(created.id())).findFirst().orElseThrow();
        assertThat(listRow.personalMarkOfIdentification()).as("PM07: not on the broad Employee Directory listing").isNull();
        assertThat(listRow.religionId()).isNull();
        assertThat(listRow.religionLabel()).isNull();
        assertThat(listRow.nationalMinorityClassification()).isNull();
        assertThat(listRow.heightFeet()).isNull();
        assertThat(listRow.heightInches()).isNull();
        assertThat(listRow.serviceBookNumber()).isNull();
        assertThat(listRow.motherLanguageId()).isNull();
        // non-restricted fields are still present on the list row
        assertThat(listRow.personalEmail()).isEqualTo(created.personalEmail());
    }

    // ---- helpers to build an update request from a prior response ------------------------------------------

    private EmployeeRequest withHeight(EmployeeResponse r, Integer feet, Integer inches) {
        return rebuild(r, r.religionId(), feet, inches, r.serviceBookNumber(), r.motherLanguageId(), r.personalMarkOfIdentification());
    }

    private EmployeeRequest withServiceBookNumber(EmployeeResponse r, Integer sbn) {
        return rebuild(r, r.religionId(), r.heightFeet(), r.heightInches(), sbn, r.motherLanguageId(), r.personalMarkOfIdentification());
    }

    private EmployeeRequest withPersonalMark(EmployeeResponse r, String mark) {
        return rebuild(r, r.religionId(), r.heightFeet(), r.heightInches(), r.serviceBookNumber(), r.motherLanguageId(), mark);
    }

    private EmployeeRequest rebuild(EmployeeResponse r, Long religionId, Integer feet, Integer inches, Integer sbn, Long motherLanguageId, String mark) {
        return new EmployeeRequest(
                r.salutation(), r.firstName(), r.middleName(), r.lastName(), r.gender(), r.dateOfBirth(), r.maritalStatus(),
                r.bloodGroup(), r.nationality(), r.motherTongue(), r.panNumber(), r.cpfAcNo(), r.uanNo(), null,
                r.personalEmail(), r.officialEmail(), r.phone(), r.officialMobile(), r.dateOfJoining(),
                r.departmentId(), r.designationId(), r.roId(), r.dpcId(), r.payScaleId(), r.status(), r.geofenceExempted(),
                r.postId(), r.isNpsEligible(), r.isEpsEligible(), r.isEpsHigherPensionEligible(), r.pranNumber(),
                religionId, feet, inches, sbn, motherLanguageId, mark);
    }
}
