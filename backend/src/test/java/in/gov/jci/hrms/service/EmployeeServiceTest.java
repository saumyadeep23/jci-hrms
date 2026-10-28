package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.entity.CityClass;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.LanguageMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ReligionMaster;
import in.gov.jci.hrms.entity.MinorityClassification;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.DuplicateEmployeeException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSuperannuationDetailsRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.LanguageMasterRepository;
import in.gov.jci.hrms.repository.ReligionMasterRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmployeeServiceTest {

    private static final Long DEPARTMENT_ID = 10L;
    private static final Long DESIGNATION_ID = 20L;
    private static final Long RO_ID = 30L;
    private static final Long DPC_ID = 40L;
    private static final Long PAY_SCALE_ID = 50L;

    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private DepartmentRepository departmentRepository;
    @Mock
    private DesignationRepository designationRepository;
    @Mock
    private RegionalOfficeRepository regionalOfficeRepository;
    @Mock
    private DepartmentalPurchaseCentreRepository dpcRepository;
    @Mock
    private EmployeeEmploymentCategoryRepository employmentCategoryRepository;
    @Mock
    private EmployeeSuperannuationDetailsRepository superannuationDetailsRepository;
    @Mock
    private EmployeeCodeGeneratorService employeeCodeGeneratorService;
    @Mock
    private CpfAcNoGeneratorService cpfAcNoGeneratorService;
    @Mock
    private in.gov.jci.hrms.repository.PostMasterRepository postMasterRepository;
    @Mock
    private in.gov.jci.hrms.repository.PostIncumbencyRepository postIncumbencyRepository;
    @Mock
    private PostIncumbencyService postIncumbencyService;
    @Mock
    private LanguageMasterRepository languageMasterRepository;
    @Mock
    private ReligionMasterRepository religionMasterRepository;
    @Mock
    private RbacSecurity rbac;

    private EmployeeService employeeService;

    private Department department;
    private Designation designation;
    private RegionalOffice regionalOffice;
    private DepartmentalPurchaseCentre dpc;

    @BeforeEach
    void setUp() {
        employeeService = new EmployeeService(
                employeeRepository, departmentRepository, designationRepository,
                regionalOfficeRepository, dpcRepository, employmentCategoryRepository,
                superannuationDetailsRepository, employeeCodeGeneratorService, cpfAcNoGeneratorService,
                postMasterRepository, postIncumbencyRepository, postIncumbencyService, rbac);
        employeeService.setLanguageMasterRepository(languageMasterRepository);
        employeeService.setReligionMasterRepository(religionMasterRepository);

        department = new Department("ENG", "Engineering");
        ReflectionTestUtils.setField(department, "id", DEPARTMENT_ID);

        designation = new Designation("Backend Developer");
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);

        regionalOffice = new RegionalOffice("RO-DEL", "Delhi RO", "Delhi", CityClass.X, true);
        ReflectionTestUtils.setField(regionalOffice, "id", RO_ID);

        dpc = new DepartmentalPurchaseCentre(regionalOffice, "DPC-DEL-01", "Delhi DPC 1", "New Delhi", "Delhi", true);
        ReflectionTestUtils.setField(dpc, "id", DPC_ID);
    }

    private EmployeeRequest validRequest() {
        return new EmployeeRequest(
                Salutation.MS, "Asha", null, "Rao", Gender.FEMALE, LocalDate.of(1990, 5, 1), MaritalStatus.SINGLE, null,
                "Indian", null, "ABCDE1234F", "CPF00001", null, "123456789012", "asha.rao@example.com", null, "9876543210", null,
                LocalDate.of(2024, 1, 15), DEPARTMENT_ID, DESIGNATION_ID, RO_ID, DPC_ID, PAY_SCALE_ID,
                EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null
        );
    }

    private void stubMasterLookups() {
        when(departmentRepository.findById(DEPARTMENT_ID)).thenReturn(Optional.of(department));
        when(designationRepository.findById(DESIGNATION_ID)).thenReturn(Optional.of(designation));
        when(regionalOfficeRepository.findById(RO_ID)).thenReturn(Optional.of(regionalOffice));
        when(dpcRepository.findById(DPC_ID)).thenReturn(Optional.of(dpc));
    }

    private Employee employeeFrom(Long id, EmployeeRequest request) {
        Employee employee = new Employee(
                "0001",
                request.salutation(), request.firstName(), request.lastName(), request.gender(),
                request.dateOfBirth(), request.maritalStatus(), request.panNumber(), request.cpfAcNo(), request.personalEmail(),
                request.phone(), request.dateOfJoining(), department, designation
        );
        employee.setRegionalOffice(regionalOffice);
        employee.setDepartmentalPurchaseCentre(dpc);
        employee.setStatus(request.status());
        ReflectionTestUtils.setField(employee, "id", id);
        return employee;
    }

    private EmployeeRequest workflowRequest(Long departmentId, Long designationId, LocalDate dateOfJoining,
                                            EmployeeStatus status, Long roId, Long dpcId, Long postId) {
        EmployeeRequest request = validRequest();
        return new EmployeeRequest(request.salutation(), request.firstName(), request.middleName(), request.lastName(), request.gender(),
                request.dateOfBirth(), request.maritalStatus(), request.bloodGroup(), request.nationality(), request.motherTongue(),
                request.panNumber(), request.cpfAcNo(), request.uanNo(), request.aadhaarNumber(), request.personalEmail(), request.officialEmail(),
                request.phone(), request.officialMobile(), dateOfJoining, departmentId, designationId, roId, dpcId, request.payScaleId(),
                status, request.geofenceExempted(), postId, request.isNpsEligible(), request.isEpsEligible(),
                request.isEpsHigherPensionEligible(), request.pranNumber(), request.religionId(), request.heightFeet(), request.heightInches(),
                request.serviceBookNumber(), request.motherLanguageId(), request.personalMarkOfIdentification());
    }

    private EmployeeRequest controlledMasterRequest(Long religionId, Long motherLanguageId) {
        EmployeeRequest request = validRequest();
        return new EmployeeRequest(request.salutation(), request.firstName(), request.middleName(), request.lastName(), request.gender(),
                request.dateOfBirth(), request.maritalStatus(), request.bloodGroup(), request.nationality(), null,
                request.panNumber(), request.cpfAcNo(), request.uanNo(), request.aadhaarNumber(), request.personalEmail(), request.officialEmail(),
                request.phone(), request.officialMobile(), request.dateOfJoining(), request.departmentId(), request.designationId(), request.roId(),
                request.dpcId(), request.payScaleId(), request.status(), request.geofenceExempted(), null, request.isNpsEligible(),
                request.isEpsEligible(), request.isEpsHigherPensionEligible(), request.pranNumber(), religionId, request.heightFeet(),
                request.heightInches(), request.serviceBookNumber(), motherLanguageId, request.personalMarkOfIdentification());
    }

    private void assertWorkflowMutationRejected(EmployeeRequest request) {
        Employee existing = employeeFrom(80L, validRequest());
        when(employeeRepository.findById(80L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> employeeService.update(80L, request))
                .isInstanceOf(in.gov.jci.hrms.exception.BusinessRuleViolationException.class);
        assertThat(existing.getDepartment().getId()).isEqualTo(DEPARTMENT_ID);
        assertThat(existing.getDesignation().getId()).isEqualTo(DESIGNATION_ID);
        assertThat(existing.getDateOfJoining()).isEqualTo(LocalDate.of(2024, 1, 15));
        assertThat(existing.getStatus()).isEqualTo(EmployeeStatus.ACTIVE);
        assertThat(existing.getRegionalOffice().getId()).isEqualTo(RO_ID);
        assertThat(existing.getDepartmentalPurchaseCentre().getId()).isEqualTo(DPC_ID);
        verify(employeeRepository, never()).saveAndFlush(any(Employee.class));
    }

    @Test
    void create_savesAndReturnsResponse() {
        EmployeeRequest request = validRequest();
        lenient().when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        stubMasterLookups();
        Employee saved = employeeFrom(1L, request);
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenReturn(saved);

        EmployeeResponse response = employeeService.create(request);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.personalEmail()).isEqualTo("asha.rao@example.com");
        assertThat(response.departmentId()).isEqualTo(DEPARTMENT_ID);
        assertThat(response.departmentName()).isEqualTo("Engineering");
        assertThat(response.designationId()).isEqualTo(DESIGNATION_ID);
        assertThat(response.roId()).isEqualTo(RO_ID);
        assertThat(response.dpcId()).isEqualTo(DPC_ID);
        assertThat(response.payScaleId()).isNull();
        assertThat(response.status()).isEqualTo(EmployeeStatus.ACTIVE);
    }

    @Test
    void create_withExplicitEmployeeCode_bypassesGenerator() {
        EmployeeRequest request = validRequest();
        stubMasterLookups();
        Employee saved = employeeFrom(7L, request);
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenReturn(saved);

        employeeService.create(request, "0099");

        verify(employeeCodeGeneratorService, never()).generateNext();
    }

    @Test
    void create_withoutOptionalMasterLinks_leavesThemNull() {
        EmployeeRequest request = new EmployeeRequest(
                Salutation.MR, "Ravi", null, "Kumar", Gender.MALE, LocalDate.of(1988, 2, 1), MaritalStatus.MARRIED, null,
                "Indian", null, "FGHIJ5678K", "CPF00003", null, null, "ravi.kumar@example.com", null, "9123456780", null,
                LocalDate.of(2024, 2, 1), DEPARTMENT_ID, DESIGNATION_ID, null, null, null,
                EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null
        );
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0002");
        when(departmentRepository.findById(DEPARTMENT_ID)).thenReturn(Optional.of(department));
        when(designationRepository.findById(DESIGNATION_ID)).thenReturn(Optional.of(designation));
        Employee saved = new Employee("0002", Salutation.MR, "Ravi", "Kumar", Gender.MALE, LocalDate.of(1988, 2, 1),
                MaritalStatus.MARRIED, "FGHIJ5678K", "CPF00003", "ravi.kumar@example.com", "9123456780",
                LocalDate.of(2024, 2, 1), department, designation);
        saved.setStatus(EmployeeStatus.ACTIVE);
        ReflectionTestUtils.setField(saved, "id", 7L);
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenReturn(saved);

        EmployeeResponse response = employeeService.create(request);

        assertThat(response.roId()).isNull();
        assertThat(response.dpcId()).isNull();
        assertThat(response.payScaleId()).isNull();
    }

    @Test
    void create_whenDepartmentMissing_throwsMasterDataNotFoundException() {
        EmployeeRequest request = validRequest();
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        when(departmentRepository.findById(DEPARTMENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> employeeService.create(request))
                .isInstanceOf(MasterDataNotFoundException.class)
                .hasMessageContaining("Department");
    }

    @Test
    void create_whenCodeOrEmailAlreadyInUse_throwsDuplicateEmployeeException() {
        EmployeeRequest request = validRequest();
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"));

        assertThatThrownBy(() -> employeeService.create(request))
                .isInstanceOf(DuplicateEmployeeException.class);
    }

    @Test
    void getById_whenFound_returnsResponse() {
        Employee employee = employeeFrom(2L, validRequest());
        when(employeeRepository.findById(2L)).thenReturn(Optional.of(employee));

        EmployeeResponse response = employeeService.getById(2L);

        assertThat(response.id()).isEqualTo(2L);
    }

    @Test
    void getById_whenMissing_throwsEmployeeNotFoundException() {
        when(employeeRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> employeeService.getById(99L))
                .isInstanceOf(EmployeeNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void list_returnsMappedPage() {
        Employee employee = employeeFrom(3L, validRequest());
        Pageable pageable = PageRequest.of(0, 10);
        Page<Employee> page = new PageImpl<>(List.of(employee), pageable, 1);
        when(employeeRepository.findAll(any(Specification.class), eq(pageable))).thenReturn(page);
        when(rbac.resolveScopedAccess(any(), eq(in.gov.jci.hrms.security.RbacPermission.EMPLOYEE_DIRECTORY_VIEW)))
                .thenReturn(ScopedAccess.allJci());

        Page<EmployeeResponse> result = employeeService.list(null, null, null, null, null, null, pageable, null);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().get(0).id()).isEqualTo(3L);
    }

    @Test
    void update_whenFound_updatesFieldsAndReturnsResponse() {
        Employee existing = employeeFrom(4L, validRequest());
        when(employeeRepository.findById(4L)).thenReturn(Optional.of(existing));
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));

        EmployeeRequest update = new EmployeeRequest(
                Salutation.MS, "Asha", null, "Verma", Gender.FEMALE, LocalDate.of(1990, 5, 1), MaritalStatus.MARRIED, null,
                "Indian", null, "ABCDE1234F", "CPF00002", null, null, "asha.verma@example.com", null, "9876543211", null,
                LocalDate.of(2024, 1, 15), DEPARTMENT_ID, DESIGNATION_ID, RO_ID, DPC_ID, PAY_SCALE_ID,
                EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null
        );

        EmployeeResponse response = employeeService.update(4L, update);

        assertThat(response.lastName()).isEqualTo("Verma");
        assertThat(response.personalEmail()).isEqualTo("asha.verma@example.com");
    }

    @Test
    void update_whenMissing_throwsEmployeeNotFoundException() {
        when(employeeRepository.findById(100L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> employeeService.update(100L, validRequest()))
                .isInstanceOf(EmployeeNotFoundException.class);
    }

    @Test
    void update_whenDuplicateEmail_throwsDuplicateEmployeeException() {
        Employee existing = employeeFrom(5L, validRequest());
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(existing));
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"));

        assertThatThrownBy(() -> employeeService.update(5L, validRequest()))
                .isInstanceOf(DuplicateEmployeeException.class);
    }

    @Test void update_rejectsCraftedDepartmentMutation() {
        assertWorkflowMutationRejected(workflowRequest(999L, DESIGNATION_ID, LocalDate.of(2024, 1, 15), EmployeeStatus.ACTIVE, RO_ID, DPC_ID, null));
    }

    @Test void update_rejectsCraftedDesignationMutation() {
        assertWorkflowMutationRejected(workflowRequest(DEPARTMENT_ID, 999L, LocalDate.of(2024, 1, 15), EmployeeStatus.ACTIVE, RO_ID, DPC_ID, null));
    }

    @Test void update_rejectsCraftedJoiningDateMutation() {
        assertWorkflowMutationRejected(workflowRequest(DEPARTMENT_ID, DESIGNATION_ID, LocalDate.of(2025, 1, 15), EmployeeStatus.ACTIVE, RO_ID, DPC_ID, null));
    }

    @Test void update_rejectsCraftedEmploymentStatusMutation() {
        assertWorkflowMutationRejected(workflowRequest(DEPARTMENT_ID, DESIGNATION_ID, LocalDate.of(2024, 1, 15), EmployeeStatus.INACTIVE, RO_ID, DPC_ID, null));
    }

    @Test void update_rejectsCraftedRegionalOfficeMutation() {
        assertWorkflowMutationRejected(workflowRequest(DEPARTMENT_ID, DESIGNATION_ID, LocalDate.of(2024, 1, 15), EmployeeStatus.ACTIVE, 999L, DPC_ID, null));
    }

    @Test void update_rejectsCraftedDpcMutation() {
        assertWorkflowMutationRejected(workflowRequest(DEPARTMENT_ID, DESIGNATION_ID, LocalDate.of(2024, 1, 15), EmployeeStatus.ACTIVE, RO_ID, 999L, null));
    }

    @Test void update_rejectsCraftedPostMutationAndDoesNotReleaseCurrentPostWhenOmitted() {
        assertWorkflowMutationRejected(workflowRequest(DEPARTMENT_ID, DESIGNATION_ID, LocalDate.of(2024, 1, 15), EmployeeStatus.ACTIVE, RO_ID, DPC_ID, 999L));
    }

    @Test void update_allowsPersonalEmailAndPreservesHistoricalMotherTongue() {
        Employee existing = employeeFrom(81L, validRequest());
        existing.setMotherTongue("Historical Bengali");
        when(employeeRepository.findById(81L)).thenReturn(Optional.of(existing));
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));
        EmployeeRequest update = workflowRequest(DEPARTMENT_ID, DESIGNATION_ID, LocalDate.of(2024, 1, 15), EmployeeStatus.ACTIVE, RO_ID, DPC_ID, null);
        update = new EmployeeRequest(update.salutation(), update.firstName(), update.middleName(), update.lastName(), update.gender(), update.dateOfBirth(), update.maritalStatus(), update.bloodGroup(), update.nationality(), null, update.panNumber(), update.cpfAcNo(), update.uanNo(), update.aadhaarNumber(), "updated@example.com", update.officialEmail(), update.phone(), update.officialMobile(), update.dateOfJoining(), update.departmentId(), update.designationId(), update.roId(), update.dpcId(), update.payScaleId(), update.status(), update.geofenceExempted(), null, update.isNpsEligible(), update.isEpsEligible(), update.isEpsHigherPensionEligible(), update.pranNumber(), update.religionId(), update.heightFeet(), update.heightInches(), update.serviceBookNumber(), update.motherLanguageId(), update.personalMarkOfIdentification());

        EmployeeResponse response = employeeService.update(81L, update);

        assertThat(response.personalEmail()).isEqualTo("updated@example.com");
        assertThat(existing.getMotherTongue()).isEqualTo("Historical Bengali");
        verify(postIncumbencyService, never()).end(any(), any());
    }

    // ---- Employee Onboarding / Edit Employee: names, gender, marital status (V146) ----

    private EmployeeRequest withNamesGenderMarital(EmployeeRequest r, String first, String middle, String last, Gender gender, MaritalStatus marital) {
        return new EmployeeRequest(r.salutation(), first, middle, last, gender, r.dateOfBirth(), marital, r.bloodGroup(), r.nationality(),
                r.motherTongue(), r.panNumber(), r.cpfAcNo(), r.uanNo(), r.aadhaarNumber(), r.personalEmail(), r.officialEmail(), r.phone(),
                r.officialMobile(), r.dateOfJoining(), r.departmentId(), r.designationId(), r.roId(), r.dpcId(), r.payScaleId(), r.status(),
                r.geofenceExempted(), r.postId(), r.isNpsEligible(), r.isEpsEligible(), r.isEpsHigherPensionEligible(), r.pranNumber(),
                r.religionId(), r.heightFeet(), r.heightInches(), r.serviceBookNumber(), r.motherLanguageId(), r.personalMarkOfIdentification());
    }

    @Test
    void create_middleAndLastNamesAreOptional_blankMeansAbsent_andPartsAreTrimmed() {
        EmployeeRequest request = withNamesGenderMarital(validRequest(), "  Saumyadeep ", "   ", "", Gender.TRANSGENDER, MaritalStatus.LEGALLY_SEPARATED);
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));

        employeeService.create(request);

        org.mockito.ArgumentCaptor<Employee> saved = org.mockito.ArgumentCaptor.forClass(Employee.class);
        verify(employeeRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getFirstName()).isEqualTo("Saumyadeep");
        assertThat(saved.getValue().getMiddleName()).isNull();
        assertThat(saved.getValue().getLastName()).isNull();
        assertThat(saved.getValue().getGender()).isEqualTo(Gender.TRANSGENDER);
        assertThat(saved.getValue().getMaritalStatus()).isEqualTo(MaritalStatus.LEGALLY_SEPARATED);
        assertThat(saved.getValue().displayName()).isEqualTo("Saumyadeep");
        assertThat(saved.getValue().firstAndLastName()).isEqualTo("Saumyadeep");
    }

    @Test
    void create_collapsesInternalSpacesAndKeepsUnicodeLetters() {
        EmployeeRequest request = withNamesGenderMarital(validRequest(), "José", "Kumar   Rao", "अनिल", Gender.MALE, MaritalStatus.SINGLE);
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));

        employeeService.create(request);

        org.mockito.ArgumentCaptor<Employee> saved = org.mockito.ArgumentCaptor.forClass(Employee.class);
        verify(employeeRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getMiddleName()).isEqualTo("Kumar Rao");
        assertThat(saved.getValue().getLastName()).isEqualTo("अनिल");
    }

    @Test
    void create_rejectsInvalidNameParts_withFieldLevelErrors_andSavesNothing() {
        EmployeeRequest request = withNamesGenderMarital(validRequest(), "Asha1", "Anne-Marie", "O'Rao", Gender.FEMALE, MaritalStatus.SINGLE);

        assertThatThrownBy(() -> employeeService.create(request, "0001"))
                .isInstanceOfSatisfying(in.gov.jci.hrms.exception.FieldValidationException.class, e -> assertThat(e.getFieldErrors())
                        .extracting(in.gov.jci.hrms.exception.FieldErrorDetail::field)
                        .containsExactly("firstName", "middleName", "lastName"));
        verify(employeeRepository, never()).saveAndFlush(any(Employee.class));
    }

    @Test
    void update_legacyNameThatBreaksTheRuleNeverBlocksAnUnrelatedEdit() {
        EmployeeRequest legacy = withNamesGenderMarital(validRequest(), "MD. ABDUL", "Sk.", "RAHMAN-2", Gender.MALE, MaritalStatus.MARRIED);
        Employee existing = employeeFrom(90L, legacy);
        existing.setMiddleName("Sk.");
        when(employeeRepository.findById(90L)).thenReturn(Optional.of(existing));
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));
        EmployeeRequest unrelatedEdit = withNamesGenderMarital(legacy, "MD. ABDUL", "Sk.", "RAHMAN-2", Gender.MALE, MaritalStatus.LEGALLY_SEPARATED);

        EmployeeResponse response = employeeService.update(90L, unrelatedEdit);

        assertThat(response.maritalStatus()).isEqualTo(MaritalStatus.LEGALLY_SEPARATED);
        assertThat(existing.getFirstName()).isEqualTo("MD. ABDUL");
        assertThat(existing.getLastName()).isEqualTo("RAHMAN-2");
    }

    @Test
    void update_aChangedNamePartIsHeldToTheRule_theUnchangedLegacyPartsAreNot() {
        EmployeeRequest legacy = withNamesGenderMarital(validRequest(), "MD. ABDUL", null, "RAHMAN-2", Gender.MALE, MaritalStatus.MARRIED);
        Employee existing = employeeFrom(91L, legacy);
        when(employeeRepository.findById(91L)).thenReturn(Optional.of(existing));
        EmployeeRequest edit = withNamesGenderMarital(legacy, "MD. ABDUL", "K2", "RAHMAN-2", Gender.MALE, MaritalStatus.MARRIED);

        assertThatThrownBy(() -> employeeService.update(91L, edit))
                .isInstanceOfSatisfying(in.gov.jci.hrms.exception.FieldValidationException.class, e -> assertThat(e.getFieldErrors())
                        .extracting(in.gov.jci.hrms.exception.FieldErrorDetail::field).containsExactly("middleName"));
        verify(employeeRepository, never()).saveAndFlush(any(Employee.class));
    }

    @Test
    void update_canClearTheOptionalLastNameOfAnExistingEmployee() {
        Employee existing = employeeFrom(92L, validRequest());
        when(employeeRepository.findById(92L)).thenReturn(Optional.of(existing));
        stubMasterLookups();
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));

        employeeService.update(92L, withNamesGenderMarital(validRequest(), "Asha", null, "  ", Gender.FEMALE, MaritalStatus.SINGLE));

        assertThat(existing.getLastName()).isNull();
        assertThat(existing.firstAndLastName()).isEqualTo("Asha");
    }

    @Test void create_mapsControlledReligionAndMotherLanguageWithoutWritingLegacyMotherTongue() {
        ReligionMaster religion = new ReligionMaster("MUSLIM", "Muslim", MinorityClassification.MINORITY, true);
        LanguageMaster language = new LanguageMaster("BEN", "Bengali", true);
        ReflectionTestUtils.setField(religion, "id", 71L);
        ReflectionTestUtils.setField(language, "id", 72L);
        stubMasterLookups();
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        when(religionMasterRepository.findById(71L)).thenReturn(Optional.of(religion));
        when(languageMasterRepository.findById(72L)).thenReturn(Optional.of(language));
        when(employeeRepository.saveAndFlush(any(Employee.class))).thenAnswer(invocation -> {
            Employee saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 90L);
            return saved;
        });

        employeeService.create(controlledMasterRequest(71L, 72L));

        org.mockito.ArgumentCaptor<Employee> saved = org.mockito.ArgumentCaptor.forClass(Employee.class);
        verify(employeeRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getReligion()).isSameAs(religion);
        assertThat(saved.getValue().getMotherLanguage()).isSameAs(language);
        assertThat(saved.getValue().getMotherTongue()).isNull();
    }

    @Test void create_rejectsUnknownControlledReligionAndMotherLanguageIds() {
        stubMasterLookups();
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        when(religionMasterRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> employeeService.create(controlledMasterRequest(999L, null)))
                .isInstanceOf(MasterDataNotFoundException.class);
        when(languageMasterRepository.findById(998L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> employeeService.create(controlledMasterRequest(null, 998L)))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void delete_whenFound_softDeletesEmployeeInstead_ofHardDeleting() {
        Employee existing = employeeFrom(6L, validRequest());
        when(employeeRepository.findById(6L)).thenReturn(Optional.of(existing));

        employeeService.delete(6L);

        assertThat(existing.getStatus()).isEqualTo(EmployeeStatus.TERMINATED);
        assertThat(existing.getDeletedAt()).isNotNull();
        verify(employeeRepository, never()).deleteById(any());
        verify(employeeRepository, never()).delete(any(Employee.class));
    }

    @Test
    void delete_whenMissing_throwsEmployeeNotFoundException() {
        when(employeeRepository.findById(101L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> employeeService.delete(101L))
                .isInstanceOf(EmployeeNotFoundException.class);
    }

    @Test
    void maskAadhaar_masksAllButLastFourDigits() {
        assertThat(EmployeeService.maskAadhaar("123456789012")).isEqualTo("XXXX-XXXX-9012");
        assertThat(EmployeeService.maskAadhaar(null)).isNull();
    }
}
