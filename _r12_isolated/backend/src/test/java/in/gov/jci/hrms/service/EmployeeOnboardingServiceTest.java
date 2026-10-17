package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import in.gov.jci.hrms.dto.EmployeeAddressRequest;
import in.gov.jci.hrms.dto.EmployeeBankAccountRequest;
import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.dto.OnboardingDependentEntry;
import in.gov.jci.hrms.dto.OnboardingDraftResponse;
import in.gov.jci.hrms.dto.OnboardingDraftUpsertRequest;
import in.gov.jci.hrms.dto.OnboardingDocumentEntry;
import in.gov.jci.hrms.dto.OnboardingEmploymentStepRequest;
import in.gov.jci.hrms.dto.OnboardingFamilyStepRequest;
import in.gov.jci.hrms.dto.OnboardingNomineeEntry;
import in.gov.jci.hrms.dto.OnboardingPersonalDetailsRequest;
import in.gov.jci.hrms.dto.OnboardingSocialProfileRequest;
import in.gov.jci.hrms.dto.OnboardingSubmitResponse;
import in.gov.jci.hrms.dto.PastServiceRecordRequest;
import in.gov.jci.hrms.dto.QualificationRequest;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.CourseType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeEmploymentCategory;
import in.gov.jci.hrms.entity.EmployeeOnboardingDraft;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.entity.FamilyRelationshipType;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.NominationType;
import in.gov.jci.hrms.entity.OnboardingStatus;
import in.gov.jci.hrms.entity.PastServiceOrganizationType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.QualificationLevel;
import in.gov.jci.hrms.entity.RecruitmentMode;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.SocialCategory;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.OnboardingDraftNotFoundException;
import in.gov.jci.hrms.repository.ContractualEngagementRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.DisabilityTypeMasterRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeBankAccountRepository;
import in.gov.jci.hrms.repository.EmployeeDependentRepository;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeFamilyDetailsRepository;
import in.gov.jci.hrms.repository.EmployeeNomineeRepository;
import in.gov.jci.hrms.repository.EmployeeOnboardingDraftRepository;
import in.gov.jci.hrms.repository.EmployeePastServiceRecordRepository;
import in.gov.jci.hrms.repository.EmployeeQualificationRepository;
import in.gov.jci.hrms.repository.EmployeeRecruitmentDetailsRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSocialProfileRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.OutsourcedDeploymentRepository;
import in.gov.jci.hrms.repository.OutsourcedSalaryBreakdownItemRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import in.gov.jci.hrms.repository.VendorMasterRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmployeeOnboardingServiceTest {

    private static final Long DRAFT_ID = 1L;
    private static final Long DEPARTMENT_ID = 10L;
    private static final Long DESIGNATION_ID = 20L;
    private static final Long POST_ID = 5L;
    private static final Long PAY_SCALE_ID = 50L;

    @Mock private EmployeeOnboardingDraftRepository draftRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private EmployeeQualificationRepository qualificationRepository;
    @Mock private EmployeePastServiceRecordRepository pastServiceRecordRepository;
    @Mock private EmployeeNomineeRepository nomineeRepository;
    @Mock private EmployeeDependentRepository dependentRepository;
    @Mock private EmployeeAddressRepository addressRepository;
    @Mock private EmployeeBankAccountRepository bankAccountRepository;
    @Mock private EmployeeEmploymentCategoryRepository employmentCategoryRepository;
    @Mock private OutsourcedSalaryBreakdownItemRepository salaryBreakdownRepository;
    @Mock private EmployeeFamilyDetailsRepository familyDetailsRepository;
    @Mock private EmployeeRecruitmentDetailsRepository recruitmentDetailsRepository;
    @Mock private EmployeeDocumentRepository documentRepository;
    @Mock private EmployeeSocialProfileRepository socialProfileRepository;
    @Mock private DisabilityTypeMasterRepository disabilityTypeMasterRepository;
    @Mock private PostMasterRepository postMasterRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private DesignationRepository designationRepository;
    @Mock private VendorMasterRepository vendorMasterRepository;
    @Mock private GradeScaleMasterRepository gradeScaleMasterRepository;
    @Mock private RegularPayFixationRepository regularPayFixationRepository;
    @Mock private ContractualEngagementRepository contractualEngagementRepository;
    @Mock private OutsourcedDeploymentRepository outsourcedDeploymentRepository;
    @Mock private EmployeeCodeGeneratorService employeeCodeGeneratorService;
    @Mock private EmployeeService employeeService;
    @Mock private PostIncumbencyService postIncumbencyService;

    private EmployeeOnboardingService onboardingService;
    private Validator validator;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        validator = Validation.buildDefaultValidatorFactory().getValidator();
        onboardingService = new EmployeeOnboardingService(
                draftRepository, employeeRepository, qualificationRepository, pastServiceRecordRepository,
                nomineeRepository, dependentRepository, addressRepository, bankAccountRepository,
                employmentCategoryRepository, salaryBreakdownRepository, familyDetailsRepository,
                recruitmentDetailsRepository, documentRepository, socialProfileRepository, disabilityTypeMasterRepository, postMasterRepository,
                departmentRepository, designationRepository, vendorMasterRepository,
                gradeScaleMasterRepository, regularPayFixationRepository, contractualEngagementRepository,
                outsourcedDeploymentRepository, employeeCodeGeneratorService, employeeService, postIncumbencyService,
                validator, objectMapper);
    }

    private EmployeeOnboardingDraft newDraft() {
        EmployeeOnboardingDraft draft = new EmployeeOnboardingDraft("OB-2026-000001", "0001", "hr-admin");
        ReflectionTestUtils.setField(draft, "id", DRAFT_ID);
        return draft;
    }

    private void stubFindDraft(EmployeeOnboardingDraft draft) {
        when(draftRepository.findById(DRAFT_ID)).thenReturn(Optional.of(draft));
    }

    private OnboardingPersonalDetailsRequest personal() {
        return personal(null, null);
    }

    private OnboardingPersonalDetailsRequest personal(Long religionId, Long motherLanguageId) {
        return personal(religionId, motherLanguageId, null, null, null);
    }

    private OnboardingPersonalDetailsRequest personal(Long religionId, Long motherLanguageId, Integer heightFeet, Integer heightInches, String personalMark) {
        return new OnboardingPersonalDetailsRequest(
                Salutation.MS, "Asha", null, "Rao", Gender.FEMALE, LocalDate.of(1990, 5, 1), MaritalStatus.SINGLE, null,
                "Indian", null, "ABCDE1234F", "CPF00001", null, "123456789012", "asha.rao@example.com", null, "9876543210", null, religionId, motherLanguageId, heightFeet, heightInches, personalMark);
    }

    private EmployeeAddressRequest address() {
        return new EmployeeAddressRequest(AddressType.PRESENT, "221B Baker Street", null, null, null,
                "Bangalore", "Bangalore", "Karnataka", "560001");
    }

    private EmployeeBankAccountRequest banking() {
        return new EmployeeBankAccountRequest("State Bank of India", "MG Road", "1234567890", "1234567890",
                "SBIN0001234", null);
    }

    private OnboardingEmploymentStepRequest employmentRegular() {
        return new OnboardingEmploymentStepRequest(
                EmploymentCategory.REGULAR, null, null, POST_ID, PAY_SCALE_ID, new BigDecimal("45000.00"),
                null, null, null, null, null, null, null, null, null, null, null, "E1", null,
                null, null, null, null,
                LocalDate.of(2026, 1, 15), 2026, RecruitmentMode.DIRECT_RECRUITMENT, "Written Test",
                null, null, "APT-001", LocalDate.of(2026, 1, 1), null, LocalDate.of(2026, 1, 10));
    }

    private GradeScaleMaster gradeScale() {
        return new GradeScaleMaster("E1", Cadre.EXECUTIVE, 9, false, new BigDecimal("30000.00"), new BigDecimal("100000.00"));
    }

    private OnboardingFamilyStepRequest family() {
        return new OnboardingFamilyStepRequest("Ram Rao", "Sita Rao", null, null,
                List.of(new OnboardingDependentEntry("Sita Rao", FamilyRelationshipType.MOTHER, LocalDate.of(1965, 1, 1), true, true)),
                List.of(new OnboardingNomineeEntry("Sita Rao", FamilyRelationshipType.MOTHER, new BigDecimal("100.00"), NominationType.PF)));
    }

    private List<OnboardingDocumentEntry> documents() {
        return List.of(new OnboardingDocumentEntry(in.gov.jci.hrms.entity.DocumentCategory.PHOTO, "Photo", "s3://photo.jpg", null));
    }

    @Test
    void personalDetails_rejectsIncompleteHeightPair() {
        assertThat(validator.validate(personal(null, null, 5, null, null)))
                .extracting(violation -> violation.getMessage())
                .contains("heightFeet and heightInches must both be supplied, or both be omitted");
    }

    // ---- V146: names, Promotion, Disability -------------------------------------------------------------

    private OnboardingPersonalDetailsRequest personalNamed(String first, String middle, String last) {
        return new OnboardingPersonalDetailsRequest(
                Salutation.MS, first, middle, last, Gender.TRANSGENDER, LocalDate.of(1990, 5, 1), MaritalStatus.LEGALLY_SEPARATED, null,
                "Indian", null, "ABCDE1234F", "CPF00001", null, "123456789012", "asha.rao@example.com", null, "9876543210", null, null, null, null, null, null);
    }

    private OnboardingEmploymentStepRequest employmentWithMode(RecruitmentMode mode) throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var node = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(employmentRegular());
        node.put("recruitmentMode", mode.name());
        return mapper.treeToValue(node, OnboardingEmploymentStepRequest.class);
    }

    private OnboardingSocialProfileRequest disability(boolean pwbd, Long typeId, in.gov.jci.hrms.entity.DisabilityBand band, String udid) {
        return new OnboardingSocialProfileRequest(SocialCategory.GEN, null, pwbd, null, typeId, null, false, false, band, udid);
    }

    private OnboardingDraftUpsertRequest onlySocialProfile(Long draftId, OnboardingSocialProfileRequest social) {
        return new OnboardingDraftUpsertRequest(draftId, null, null, null, null, null, null, null, null, null, null, null, social);
    }

    @Test
    void finalize_reportsNameRuleViolationsAsFieldMessages_beforeCreatingAnything() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        onboardingService.upsert(new OnboardingDraftUpsertRequest(DRAFT_ID, null, personalNamed("Asha1", "Anne-Marie", "O'Rao"), null, null, null, null, null, null, null, null, null, null), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("personal.firstName: First name may contain letters and single spaces only")
                .hasMessageContaining("personal.middleName: Middle name may contain letters")
                .hasMessageContaining("personal.lastName: Last name may contain letters");
        verify(employeeService, never()).create(any(), any());
    }

    @Test
    void finalize_doesNotRequireMiddleOrLastName_andTreatsBlankAsAbsent() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        onboardingService.upsert(new OnboardingDraftUpsertRequest(DRAFT_ID, null, personalNamed("  Saumyadeep ", "   ", null), null, null, null, null, null, null, null, null, null, null), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)          // other groups are still missing ...
                .hasMessageContaining("presentAddress")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("personal.firstName").doesNotContain("personal.middleName").doesNotContain("personal.lastName"));
    }

    @Test
    void upsert_rejectsPromotionAsANewRecruitmentMode_withAFieldError() throws Exception {
        // rejected before the draft is even loaded - nothing is written
        OnboardingEmploymentStepRequest promotion = employmentWithMode(RecruitmentMode.PROMOTION);

        assertThatThrownBy(() -> onboardingService.upsert(new OnboardingDraftUpsertRequest(DRAFT_ID, null, null, null, null, null, null, null, null, promotion, null, null, null), null))
                .isInstanceOfSatisfying(in.gov.jci.hrms.exception.FieldValidationException.class, e -> {
                    assertThat(e.getFieldErrors()).extracting(in.gov.jci.hrms.exception.FieldErrorDetail::field).containsExactly("employment.recruitmentMode");
                    assertThat(e.getMessage()).contains("Post Movement / Promotion workflow");
                });
    }

    @Test
    void upsert_stillAcceptsEveryOtherRecruitmentMode() throws Exception {
        for (RecruitmentMode mode : List.of(RecruitmentMode.DIRECT_RECRUITMENT, RecruitmentMode.DEPUTATION, RecruitmentMode.COMPASSIONATE, RecruitmentMode.ABSORPTION)) {
            EmployeeOnboardingDraft draft = newDraft();
            when(draftRepository.findById(DRAFT_ID)).thenReturn(Optional.of(draft));

            OnboardingDraftResponse response = onboardingService.upsert(new OnboardingDraftUpsertRequest(DRAFT_ID, null, null, null, null, null, null, null, null, employmentWithMode(mode), null, null, null), null);

            assertThat(response.employment().recruitmentMode()).isEqualTo(mode);
        }
    }

    @Test
    void finalize_rejectsPromotionRecruitmentMode_fromAnOlderDraft() throws Exception {
        // an in-progress draft created before this rule may still hold PROMOTION in its stored JSON
        EmployeeOnboardingDraft draft = newDraft();
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var root = mapper.createObjectNode();
        root.set("employment", mapper.valueToTree(employmentWithMode(RecruitmentMode.PROMOTION)));
        draft.setStepPayloadsJson(mapper.writeValueAsString(root));
        stubFindDraft(draft);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("employment.recruitmentMode: Promotion is not a selectable recruitment mode");
        verify(employeeService, never()).create(any(), any());
    }

    @Test
    void finalize_declaredDisabilityWithoutTypeBandOrUdid_reportsEachField_beforeCreatingAnything() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        onboardingService.upsert(onlySocialProfile(DRAFT_ID, disability(true, null, null, null)), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("socialProfile.disabilityTypeId: Disability type is required")
                .hasMessageContaining("socialProfile.disabilityBand: Disability percentage band is required")
                .hasMessageContaining("socialProfile.udid: UDID is required");
        verify(employeeService, never()).create(any(), any());
    }

    @Test
    void finalize_invalidUdid_isReportedWithTheFormatMessage_andNeverEchoed() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        var type = new in.gov.jci.hrms.entity.DisabilityTypeMaster("VH", "Visually Handicapped (VH)", true);
        ReflectionTestUtils.setField(type, "id", 1L);
        when(disabilityTypeMasterRepository.findById(1L)).thenReturn(Optional.of(type));
        onboardingService.upsert(onlySocialProfile(DRAFT_ID, disability(true, 1L, in.gov.jci.hrms.entity.DisabilityBand.AT_LEAST_40, "AB123")), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("socialProfile.udid: UDID must be 2 letters followed by 16 digits")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("AB123 "));
    }

    @Test
    void finalize_udidHeldByAnotherEmployee_isRejected() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        var type = new in.gov.jci.hrms.entity.DisabilityTypeMaster("HH", "Hearing Handicapped (HH)", true);
        ReflectionTestUtils.setField(type, "id", 2L);
        when(disabilityTypeMasterRepository.findById(2L)).thenReturn(Optional.of(type));
        when(socialProfileRepository.existsByUdidAndEmployeeIdNot("AB1234567890123456", -1L)).thenReturn(true);
        onboardingService.upsert(onlySocialProfile(DRAFT_ID, disability(true, 2L, in.gov.jci.hrms.entity.DisabilityBand.BELOW_40, "ab1234567890123456")), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("socialProfile.udid: This UDID is already recorded for another employee.");
    }

    @Test
    void finalize_validDisability_isNotReportedAsAnError() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        var type = new in.gov.jci.hrms.entity.DisabilityTypeMaster("OH", "Orthopedically Handicapped (OH)", true);
        ReflectionTestUtils.setField(type, "id", 3L);
        when(disabilityTypeMasterRepository.findById(3L)).thenReturn(Optional.of(type));
        onboardingService.upsert(onlySocialProfile(DRAFT_ID, disability(true, 3L, in.gov.jci.hrms.entity.DisabilityBand.AT_LEAST_40, "ab1234567890123456")), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)   // the other groups are still missing
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("socialProfile.udid").doesNotContain("socialProfile.disability"));
    }

    private OnboardingDraftUpsertRequest fullUpsertRequest(Long draftId) {
        return new OnboardingDraftUpsertRequest(draftId, null, personal(), address(), null, true, banking(),
                List.of(new QualificationRequest(QualificationLevel.GRADUATION, "B.Tech", null, "Delhi University",
                        "IIT Delhi", 2015, new BigDecimal("82.50"), null, CourseType.FULL_TIME, true, null)),
                List.of(new PastServiceRecordRequest("TCS", PastServiceOrganizationType.PRIVATE_SECTOR, "Engineer",
                        LocalDate.of(2018, 1, 1), LocalDate.of(2023, 1, 1), null, null, null, false, null, null, null, null)),
                employmentRegular(), family(), documents(), new OnboardingSocialProfileRequest(SocialCategory.GEN, null, false, null, null, null, false, false));
    }

    @Test
    void upsert_withNoDraftId_startsNewDraft() {
        when(employeeCodeGeneratorService.generateNext()).thenReturn("0001");
        when(draftRepository.nextDraftCodeSequence()).thenReturn(1L);
        when(draftRepository.saveAndFlush(any(EmployeeOnboardingDraft.class))).thenAnswer(invocation -> {
            EmployeeOnboardingDraft draft = invocation.getArgument(0);
            ReflectionTestUtils.setField(draft, "id", DRAFT_ID);
            return draft;
        });

        OnboardingDraftResponse response = onboardingService.upsert(
                new OnboardingDraftUpsertRequest(null, 1, personal(), null, null, null, null, null, null, null, null, null, null),
                "hr-admin");

        assertThat(response.id()).isEqualTo(DRAFT_ID);
        assertThat(response.employeeCode()).isEqualTo("0001");
        assertThat(response.draftCode()).isEqualTo("OB-" + Year.now().getValue() + "-000001");
        assertThat(response.status()).isEqualTo(OnboardingStatus.IN_PROGRESS);
        assertThat(response.personal()).isEqualTo(personal());
    }

    @Test
    void upsert_withDraftId_mergesWithoutClobberingUntouchedGroups() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        onboardingService.upsert(new OnboardingDraftUpsertRequest(DRAFT_ID, 1, personal(), null, null, null, null, null, null, null, null, null, null), null);

        OnboardingDraftResponse response = onboardingService.upsert(
                new OnboardingDraftUpsertRequest(DRAFT_ID, 2, null, address(), null, true, null, null, null, null, null, null, null), null);

        assertThat(response.personal()).isEqualTo(personal());
        assertThat(response.presentAddress()).isEqualTo(address());
        assertThat(response.currentStep()).isEqualTo(2);
    }

    @Test
    void upsert_onDraftNotInProgress_throwsBusinessRuleViolationException() {
        EmployeeOnboardingDraft draft = newDraft();
        draft.setStatus(OnboardingStatus.CANCELLED);
        stubFindDraft(draft);

        assertThatThrownBy(() -> onboardingService.upsert(
                new OnboardingDraftUpsertRequest(DRAFT_ID, null, personal(), null, null, null, null, null, null, null, null, null, null), null))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void getById_whenMissing_throwsOnboardingDraftNotFoundException() {
        when(draftRepository.findById(anyLong())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> onboardingService.getById(99L))
                .isInstanceOf(OnboardingDraftNotFoundException.class);
    }

    @Test
    void deleteDraft_deletesDraftPermanently() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);

        onboardingService.deleteDraft(DRAFT_ID);

        verify(draftRepository).delete(draft);
    }

    @Test
    void finalizeOnboarding_withMissingGroups_throwsBusinessRuleViolationException() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        onboardingService.upsert(new OnboardingDraftUpsertRequest(DRAFT_ID, null, personal(), null, null, null, null, null, null, null, null, null, null), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("presentAddress");
        verify(employeeService, never()).create(any(), any());
    }

    @Test
    void finalizeOnboarding_whenNomineeSharesDoNotSumTo100_throwsBusinessRuleViolationException() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        OnboardingFamilyStepRequest badFamily = new OnboardingFamilyStepRequest("Ram Rao", null, null, null, List.of(),
                List.of(new OnboardingNomineeEntry("Sita Rao", FamilyRelationshipType.MOTHER, new BigDecimal("60.00"), NominationType.PF)));
        onboardingService.upsert(new OnboardingDraftUpsertRequest(
                DRAFT_ID, null, personal(), address(), null, true, banking(), List.of(), List.of(), employmentRegular(), badFamily, documents(), null), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("100%");
    }

    @Test
    void finalizeOnboarding_happyPath_createsEmployeeAndPostIncumbencyAndMarksSubmitted() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        onboardingService.upsert(fullUpsertRequest(DRAFT_ID), null);
        onboardingService.upsert(new OnboardingDraftUpsertRequest(DRAFT_ID, 1, personal(71L, 72L, 5, 7, "Small scar on chin"), null, null, null, null, null, null, null, null, null, null), null);

        Department department = new Department("ENG", "Engineering");
        ReflectionTestUtils.setField(department, "id", DEPARTMENT_ID);
        Designation designation = new Designation("Backend Developer");
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);
        PostMaster post = new PostMaster("POST-001", "Backend Developer", department, designation, true);
        ReflectionTestUtils.setField(post, "id", POST_ID);
        post.setVacancyStatus(VacancyStatus.VACANT);
        post.setBudgeted(true);
        when(postMasterRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(gradeScaleMasterRepository.findByScaleCode("E1")).thenReturn(Optional.of(gradeScale()));

        EmployeeResponse createdEmployee = new EmployeeResponse(
                100L, "0001", "EMP000001", null, Salutation.MS, "Asha", null, "Rao", "Asha Rao", Gender.FEMALE,
                LocalDate.of(1990, 5, 1), MaritalStatus.SINGLE, null, "Indian", null, "ABCDE1234F", "XXXX-XXXX-9012",
                "asha.rao@example.com", null, "9876543210", null, LocalDate.of(2026, 1, 15),
                DEPARTMENT_ID, "Engineering", DESIGNATION_ID, "Backend Developer", null, null, null, null,
                null, "E1", EmployeeStatus.ACTIVE, false, null, Instant.now(), Instant.now(), null, null, null, null, null, false, false, false, null,
                null, null, null, null, null, null, null, null, null, null);
        when(employeeService.create(any(EmployeeRequest.class), eq("0001"))).thenReturn(createdEmployee);

        Employee employee = new Employee("0001", Salutation.MS, "Asha", "Rao", Gender.FEMALE, LocalDate.of(1990, 5, 1),
                MaritalStatus.SINGLE, "ABCDE1234F", "CPF00001", "asha.rao@example.com", "9876543210", LocalDate.of(2026, 1, 15),
                department, designation);
        ReflectionTestUtils.setField(employee, "id", 100L);
        when(employeeRepository.getReferenceById(100L)).thenReturn(employee);

        OnboardingSubmitResponse response = onboardingService.finalizeOnboarding(DRAFT_ID);

        assertThat(response.employeeId()).isEqualTo(100L);
        ArgumentCaptor<EmployeeRequest> employeeRequest = ArgumentCaptor.forClass(EmployeeRequest.class);
        verify(employeeService).create(employeeRequest.capture(), eq("0001"));
        assertThat(employeeRequest.getValue().religionId()).isEqualTo(71L);
        assertThat(employeeRequest.getValue().motherLanguageId()).isEqualTo(72L);
        assertThat(employeeRequest.getValue().motherTongue()).isNull();
        assertThat(employeeRequest.getValue().heightFeet()).isEqualTo(5);
        assertThat(employeeRequest.getValue().heightInches()).isEqualTo(7);
        assertThat(employeeRequest.getValue().personalMarkOfIdentification()).isEqualTo("Small scar on chin");
        assertThat(post.getVacancyStatus()).isEqualTo(VacancyStatus.OCCUPIED);
        verify(qualificationRepository).save(any());
        verify(pastServiceRecordRepository).save(any());
        verify(bankAccountRepository).save(any());
        verify(addressRepository, times(2)).save(any());
        verify(employmentCategoryRepository).save(any());
        verify(regularPayFixationRepository).save(any());
        verify(recruitmentDetailsRepository).save(any());
        verify(familyDetailsRepository).save(any());
        verify(dependentRepository).save(any());
        verify(nomineeRepository).save(any());
        verify(documentRepository).save(any());
        verify(postIncumbencyService).create(any());
        verify(draftRepository).delete(draft);
    }

    /** The onboarding wizard no longer collects the legacy Pay Scale dropdown - REGULAR must succeed on scaleCode alone (V52 loosened chk_regular_data to allow this). */
    @Test
    void finalizeOnboarding_regularWithoutPayScaleId_succeedsUsingScaleCodeOnly() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        OnboardingEmploymentStepRequest employmentWithoutPayScale = new OnboardingEmploymentStepRequest(
                EmploymentCategory.REGULAR, null, null, POST_ID, null, new BigDecimal("45000.00"),
                null, null, null, null, null, null, null, null, null, null, null, "E1", null,
                null, null, null, null,
                LocalDate.of(2026, 1, 15), 2026, RecruitmentMode.DIRECT_RECRUITMENT, "Written Test",
                null, null, "APT-001", LocalDate.of(2026, 1, 1), null, LocalDate.of(2026, 1, 10));
        onboardingService.upsert(new OnboardingDraftUpsertRequest(
                DRAFT_ID, null, personal(71L, 72L, 5, 7, "Small scar on chin"), address(), null, true, banking(), List.of(), List.of(), employmentWithoutPayScale, family(), documents(), new OnboardingSocialProfileRequest(SocialCategory.GEN, null, false, null, null, null, false, false)), null);

        Department department = new Department("ENG", "Engineering");
        ReflectionTestUtils.setField(department, "id", DEPARTMENT_ID);
        Designation designation = new Designation("Backend Developer");
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);
        PostMaster post = new PostMaster("POST-001", "Backend Developer", department, designation, true);
        ReflectionTestUtils.setField(post, "id", POST_ID);
        post.setVacancyStatus(VacancyStatus.VACANT);
        post.setBudgeted(true);
        when(postMasterRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(gradeScaleMasterRepository.findByScaleCode("E1")).thenReturn(Optional.of(gradeScale()));

        EmployeeResponse createdEmployee = new EmployeeResponse(
                100L, "0001", "EMP000001", null, Salutation.MS, "Asha", null, "Rao", "Asha Rao", Gender.FEMALE,
                LocalDate.of(1990, 5, 1), MaritalStatus.SINGLE, null, "Indian", null, "ABCDE1234F", "XXXX-XXXX-9012",
                "asha.rao@example.com", null, "9876543210", null, LocalDate.of(2026, 1, 15),
                DEPARTMENT_ID, "Engineering", DESIGNATION_ID, "Backend Developer", null, null, null, null,
                null, null, EmployeeStatus.ACTIVE, false, null, Instant.now(), Instant.now(), null, null, null, null, null, false, false, false, null,
                null, null, null, null, null, null, null, null, null, null);
        when(employeeService.create(any(EmployeeRequest.class), eq("0001"))).thenReturn(createdEmployee);

        Employee employee = new Employee("0001", Salutation.MS, "Asha", "Rao", Gender.FEMALE, LocalDate.of(1990, 5, 1),
                MaritalStatus.SINGLE, "ABCDE1234F", "CPF00001", "asha.rao@example.com", "9876543210", LocalDate.of(2026, 1, 15),
                department, designation);
        ReflectionTestUtils.setField(employee, "id", 100L);
        when(employeeRepository.getReferenceById(100L)).thenReturn(employee);

        OnboardingSubmitResponse response = onboardingService.finalizeOnboarding(DRAFT_ID);

        assertThat(response.employeeId()).isEqualTo(100L);
        ArgumentCaptor<EmployeeEmploymentCategory> captor = ArgumentCaptor.forClass(EmployeeEmploymentCategory.class);
        verify(employmentCategoryRepository).save(captor.capture());
        assertThat(captor.getValue().getGradeScale().getScaleCode()).isEqualTo("E1");
        assertThat(captor.getValue().getRegularBasicPay()).isEqualByComparingTo("45000.00");
    }

    @Test
    void finalizeOnboarding_regularWithoutPost_throwsBusinessRuleViolationException() {
        EmployeeOnboardingDraft draft = newDraft();
        stubFindDraft(draft);
        OnboardingEmploymentStepRequest incompleteEmployment = new OnboardingEmploymentStepRequest(
                EmploymentCategory.REGULAR, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null,
                LocalDate.of(2026, 1, 15), 2026, RecruitmentMode.DIRECT_RECRUITMENT, "Written Test",
                null, null, "APT-001", LocalDate.of(2026, 1, 1), null, LocalDate.of(2026, 1, 10));
        onboardingService.upsert(new OnboardingDraftUpsertRequest(
                DRAFT_ID, null, personal(), address(), null, true, banking(), List.of(), List.of(), incompleteEmployment, family(), documents(), null), null);

        assertThatThrownBy(() -> onboardingService.finalizeOnboarding(DRAFT_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("postId");
    }
}
