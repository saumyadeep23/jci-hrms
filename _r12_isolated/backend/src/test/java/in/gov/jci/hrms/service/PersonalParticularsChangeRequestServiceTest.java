package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestResponse;
import in.gov.jci.hrms.dto.SocialProfileResponse;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LanguageMaster;
import in.gov.jci.hrms.entity.MinorityClassification;
import in.gov.jci.hrms.entity.PersonalParticularType;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequestStatus;
import in.gov.jci.hrms.entity.ReligionMaster;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.DuplicatePendingChangeRequestException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.DisabilityTypeMasterRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LanguageMasterRepository;
import in.gov.jci.hrms.repository.ReligionMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PIMS Personal Particulars Phase 2 (V127) - Sports Quota/Ex-Servicemen/
 * Disability Particulars RESTRICTED_CHANGE_REQUEST governance. Covers the
 * spec's own BIO/DIS acceptance IDs that are genuinely service-layer
 * concerns (composite atomicity, staleness, IDOR, no-mutation-on-submit/
 * reject) - mirrors CpfTransactionDisputeServiceTest's setup/fixture style.
 */
@SpringBootTest
@Transactional
class PersonalParticularsChangeRequestServiceTest {

    @Autowired private PersonalParticularsChangeRequestService changeRequestService;
    @Autowired private EmployeeSocialProfileService socialProfileService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private DisabilityTypeMasterRepository disabilityTypeMasterRepository;
    @Autowired private ReligionMasterRepository religionMasterRepository;
    @Autowired private LanguageMasterRepository languageMasterRepository;
    @Autowired private EmployeeService employeeService;

    private Employee employeeA;
    private Employee employeeB;
    private DisabilityTypeMaster visualImpairment;
    private ReligionMaster hindu;
    private ReligionMaster muslim;
    private LanguageMaster bengali;
    private LanguageMaster hindi;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("PPCRTEST", "Personal Particulars Test Dept"));
        Designation designation = designationRepository.save(new Designation("Personal Particulars Test Officer"));
        employeeA = employeeRepository.save(new Employee("EMP-PPCR-A", "Particulars", "OwnerA", "ppcrA@example.com",
                LocalDate.of(2015, 1, 1), department, designation));
        Employee pendingEmployeeB = new Employee("EMP-PPCR-B", "Particulars", "OwnerB", "ppcrB@example.com",
                LocalDate.of(2015, 1, 1), department, designation);
        pendingEmployeeB.setCpfAcNo("CPF00003");
        pendingEmployeeB.setPanNumber("CBCDE1234F");
        employeeB = employeeRepository.save(pendingEmployeeB);

        visualImpairment = disabilityTypeMasterRepository.findByCode("VISUAL_IMPAIRMENT")
                .orElseThrow(() -> new IllegalStateException("V127 seed data missing VISUAL_IMPAIRMENT"));
        hindu = religionMasterRepository.findByCode("HINDU")
                .orElseThrow(() -> new IllegalStateException("V126 seed data missing HINDU"));
        muslim = religionMasterRepository.findByCode("MUSLIM")
                .orElseThrow(() -> new IllegalStateException("V126 seed data missing MUSLIM"));
        bengali = languageMasterRepository.findByCode("BENGALI")
                .orElseThrow(() -> new IllegalStateException("V126 seed data missing BENGALI"));
        hindi = languageMasterRepository.findByCode("HINDI")
                .orElseThrow(() -> new IllegalStateException("V126 seed data missing HINDI"));
    }

    private PersonalParticularsChangeRequestCreateRequest ewsRequest(boolean requested) {
        return new PersonalParticularsChangeRequestCreateRequest(
                PersonalParticularType.EWS, requested, null, null, null, null, null, null,
                "EWS classification correction.", null, null);
    }

    private PersonalParticularsChangeRequestCreateRequest exServicemenRequest(boolean requested) {
        return new PersonalParticularsChangeRequestCreateRequest(
                PersonalParticularType.EX_SERVICEMEN, null, requested, null, null, null, null, null,
                "Discharged from Army service.", null, null);
    }

    private PersonalParticularsChangeRequestCreateRequest disabilityRequest(boolean isPwbd, Long typeId, BigDecimal percentage, String attachmentKey) {
        return new PersonalParticularsChangeRequestCreateRequest(
                PersonalParticularType.DISABILITY_PARTICULARS, null, null, isPwbd, typeId, percentage, null, null,
                "Certified by medical board.", attachmentKey, attachmentKey != null ? "certificate.pdf" : null);
    }

    private PersonalParticularsChangeRequestCreateRequest religionRequest(Long religionId) {
        return new PersonalParticularsChangeRequestCreateRequest(
                PersonalParticularType.RELIGION, null, null, null, null, null, religionId, null,
                "Correcting religion recorded at onboarding.", null, null);
    }

    private PersonalParticularsChangeRequestCreateRequest motherLanguageRequest(Long motherLanguageId) {
        return new PersonalParticularsChangeRequestCreateRequest(
                PersonalParticularType.MOTHER_LANGUAGE, null, null, null, null, null, null, motherLanguageId,
                "Correcting mother language recorded at onboarding.", null, null);
    }

    // ---------------------------------------------------------------------------------------------- BIO: EWS / Ex-Servicemen

    @Test // BIO06, DIS26 (submit never mutates the profile)
    void raiseEws_doesNotMutateProfile_untilApproved() {
        PersonalParticularsChangeRequestResponse response = changeRequestService.raise(employeeA.getId(), ewsRequest(true));

        assertThat(response.status()).isEqualTo(PersonalParticularsChangeRequestStatus.PENDING);
        assertThat(response.requestNumber()).startsWith("PPCR-");
        assertThat(socialProfileService.getByEmployeeOrDefault(employeeA.getId()).isEws()).isFalse();
    }

    @Test // BIO06 - duplicate pending request for the same field is rejected with a clean 409-mapped exception
    void raiseEws_duplicatePending_isRejected() {
        changeRequestService.raise(employeeA.getId(), ewsRequest(true));

        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), ewsRequest(true)))
                .isInstanceOf(DuplicatePendingChangeRequestException.class);
    }

    @Test // BIO08/BIO09 - HR approval actually applies the requested value, atomically via EmployeeSocialProfileService
    void approveEws_appliesValue() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), ewsRequest(true));

        PersonalParticularsChangeRequestResponse approved = changeRequestService.approve(raised.id(), "Verified achievement certificate.", raised.version(), null);

        assertThat(approved.status()).isEqualTo(PersonalParticularsChangeRequestStatus.APPROVED);
        assertThat(socialProfileService.getByEmployeeOrDefault(employeeA.getId()).isEws()).isTrue();
    }

    @Test // DIS28 analog - rejection never mutates the profile
    void rejectEws_doesNotMutateProfile() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), ewsRequest(true));

        PersonalParticularsChangeRequestResponse rejected = changeRequestService.reject(raised.id(), "Not supported by evidence.", raised.version(), null);

        assertThat(rejected.status()).isEqualTo(PersonalParticularsChangeRequestStatus.REJECTED);
        assertThat(socialProfileService.getByEmployeeOrDefault(employeeA.getId()).isEws()).isFalse();
    }

    @Test
    void approveExServiceman_appliesValue() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), exServicemenRequest(true));
        changeRequestService.approve(raised.id(), null, raised.version(), null);

        assertThat(socialProfileService.getByEmployeeOrDefault(employeeA.getId()).isExServiceman()).isTrue();
    }

    // ---------------------------------------------------------------------------------------------- DIS: Disability Particulars

    @Test // DISABILITY_EVIDENCE_POLICY = mandatory at submission
    void raiseDisability_withoutEvidence_isRejected() {
        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), disabilityRequest(true, visualImpairment.getId(), new BigDecimal("55"), null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("evidence");
    }

    @Test // DIS25 - Disability=YES validates required related fields (type is mandatory)
    void raiseDisability_pwbdTrueWithoutType_isRejected() {
        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), disabilityRequest(true, null, new BigDecimal("55"), "s3/evidence.pdf")))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test // Unknown disability type id is rejected, not silently accepted
    void raiseDisability_unknownTypeId_isRejected() {
        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), disabilityRequest(true, 999_999L, new BigDecimal("55"), "s3/evidence.pdf")))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test // DIS23/24 applied to the REQUEST itself - Disability=NO can never carry a requested type/percentage forward
    void raiseDisability_pwbdFalse_clearsTypeAndPercentageInRequestedSnapshot() {
        PersonalParticularsChangeRequestResponse response = changeRequestService.raise(
                employeeA.getId(), disabilityRequest(false, null, null, "s3/evidence.pdf"));

        assertThat(response.requestedValues().isPwbd()).isFalse();
        assertThat(response.requestedValues().disabilityTypeId()).isNull();
        assertThat(response.requestedValues().disabilityPercentage()).isNull();
    }

    @Test // DIS27 - composite atomicity: status+type+percentage (and its derived band) all apply together
    void approveDisability_appliesCompositeStateAtomically() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(
                employeeA.getId(), disabilityRequest(true, visualImpairment.getId(), new BigDecimal("46"), "s3/evidence.pdf"));

        changeRequestService.approve(raised.id(), "Verified.", raised.version(), null);

        SocialProfileResponse profile = socialProfileService.getByEmployeeOrDefault(employeeA.getId());
        assertThat(profile.isPwbd()).isTrue();
        assertThat(profile.disabilityTypeId()).isEqualTo(visualImpairment.getId());
        assertThat(profile.disabilityPercentage()).isEqualByComparingTo("46");
        assertThat(profile.disabilityPercentageBand().name()).isEqualTo("PCT_40_49"); // DIS16
    }

    @Test // DIS29 - a request cannot overwrite the authoritative record if it changed after the request was raised
    void approveDisability_staleUnderlyingRecord_isRejected() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(
                employeeA.getId(), disabilityRequest(true, visualImpairment.getId(), new BigDecimal("46"), "s3/evidence.pdf"));

        // Simulate an intervening direct HR edit (or a different, faster-approved request) changing the
        // authoritative record after this request's snapshot was taken.
        socialProfileService.applyDisabilityParticulars(employeeA.getId(), true, visualImpairment.getId(), new BigDecimal("70"));

        assertThatThrownBy(() -> changeRequestService.approve(raised.id(), "Verified.", raised.version(), null))
                .isInstanceOf(ConcurrencyConflictException.class);

        // And the intervening state is untouched by the failed approval attempt.
        assertThat(socialProfileService.getByEmployeeOrDefault(employeeA.getId()).disabilityPercentage()).isEqualByComparingTo("70");
    }

    @Test // DIS31 - IDOR protection, same pattern as CpfTransactionDisputeServiceTest
    void getMine_anotherEmployeesRequest_isRejected_idorProtection() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), ewsRequest(true));

        assertThatThrownBy(() -> changeRequestService.getMine(employeeB.getId(), raised.id()))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void withdraw_onlyFromPending_thenCannotBeApproved() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), ewsRequest(true));

        PersonalParticularsChangeRequestResponse withdrawn = changeRequestService.withdraw(employeeA.getId(), raised.id());
        assertThat(withdrawn.status()).isEqualTo(PersonalParticularsChangeRequestStatus.WITHDRAWN);

        assertThatThrownBy(() -> changeRequestService.approve(raised.id(), null, withdrawn.version(), null))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // ---------------------------------------------------------------------------------------------- Direct-edit coherence (EmployeeSocialProfileService)

    @Test // DIS23/24 on the direct HR-edit path too, not just change-request approval
    void applyDisabilityParticulars_pwbdFalse_alwaysClearsTypeAndPercentage() {
        socialProfileService.applyDisabilityParticulars(employeeA.getId(), true, visualImpairment.getId(), new BigDecimal("60"));
        assertThat(socialProfileService.getByEmployeeOrDefault(employeeA.getId()).isPwbd()).isTrue();

        socialProfileService.applyDisabilityParticulars(employeeA.getId(), false, visualImpairment.getId(), new BigDecimal("60"));

        SocialProfileResponse profile = socialProfileService.getByEmployeeOrDefault(employeeA.getId());
        assertThat(profile.isPwbd()).isFalse();
        assertThat(profile.disabilityTypeId()).isNull();
        assertThat(profile.disabilityPercentage()).isNull();
        assertThat(profile.disabilityPercentageBand()).isNull();
    }

    // ---------------------------------------------------------------------------------------------- REL/ML: Religion / Mother Language (V128)

    @Test // REL12/REL15/REL16 - approval updates Religion exactly once and the derived Minority Classification reflects it
    void approveReligion_appliesValueAndDerivesMinorityClassification() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), religionRequest(muslim.getId()));

        PersonalParticularsChangeRequestResponse approved = changeRequestService.approve(raised.id(), "Verified against school certificate.", raised.version(), null);

        assertThat(approved.status()).isEqualTo(PersonalParticularsChangeRequestStatus.APPROVED);
        Employee reloaded = employeeRepository.findById(employeeA.getId()).orElseThrow();
        assertThat(reloaded.getReligion().getId()).isEqualTo(muslim.getId());
        assertThat(reloaded.deriveNationalMinorityClassification()).isEqualTo(MinorityClassification.MINORITY); // REL05
    }

    @Test // REL13 - submit never mutates Employee
    void raiseReligion_doesNotMutateEmployee_untilApproved() {
        changeRequestService.raise(employeeA.getId(), religionRequest(muslim.getId()));

        Employee reloaded = employeeRepository.findById(employeeA.getId()).orElseThrow();
        assertThat(reloaded.getReligion()).isNull();
    }

    @Test // REL14 - requested Religion must be a valid controlled master value
    void raiseReligion_unknownId_isRejected() {
        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), religionRequest(999_999L)))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void raiseReligion_missingId_isRejected() {
        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), religionRequest(null)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test // REL08 - Minority Classification is never independently written; only religionId is ever applied
    void religionRequestedSnapshot_neverCarriesAClientSuppliedMinorityValue() {
        // PersonalParticularsChangeRequestCreateRequest has no requestedMinorityClassification field at
        // all - this is a structural guarantee, not a runtime one, but this test documents/locks it:
        // approving only ever calls EmployeeService.applyReligionChange(employeeId, religionId), which
        // has no minority parameter to accept one through even if a future caller tried.
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), religionRequest(hindu.getId()));
        assertThat(raised.requestedValues().nationalMinorityClassification()).isEqualTo(MinorityClassification.NON_MINORITY); // display-only, derived
    }

    @Test // REL18 - stale Religion request cannot overwrite newer authoritative value
    void approveReligion_staleUnderlyingRecord_isRejected() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), religionRequest(muslim.getId()));

        // Simulate an intervening direct HR edit after the request was raised.
        employeeService.applyReligionChange(employeeA.getId(), hindu.getId());

        assertThatThrownBy(() -> changeRequestService.approve(raised.id(), "Verified.", raised.version(), null))
                .isInstanceOf(ConcurrencyConflictException.class);
        assertThat(employeeRepository.findById(employeeA.getId()).orElseThrow().getReligion().getId()).isEqualTo(hindu.getId());
    }

    @Test // REL17 - rejection leaves Religion unchanged
    void rejectReligion_doesNotMutateEmployee() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), religionRequest(muslim.getId()));

        changeRequestService.reject(raised.id(), "Not supported by evidence.", raised.version(), null);

        assertThat(employeeRepository.findById(employeeA.getId()).orElseThrow().getReligion()).isNull();
    }

    @Test // REL19 - duplicate active Religion request blocked
    void raiseReligion_duplicatePending_isRejected() {
        changeRequestService.raise(employeeA.getId(), religionRequest(muslim.getId()));

        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), religionRequest(hindu.getId())))
                .isInstanceOf(DuplicatePendingChangeRequestException.class);
    }

    @Test // ML11 - controlled motherLanguage persists on approval
    void approveMotherLanguage_appliesValue() {
        PersonalParticularsChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), motherLanguageRequest(bengali.getId()));

        changeRequestService.approve(raised.id(), null, raised.version(), null);

        assertThat(employeeRepository.findById(employeeA.getId()).orElseThrow().getMotherLanguage().getId()).isEqualTo(bengali.getId());
    }

    @Test // ML12 - existing populated motherLanguage not silently overwritten by an unrelated action; only an approved request changes it
    void motherLanguageRequest_leavesExistingValueUntouchedUntilApproved() {
        employeeService.applyMotherLanguageChange(employeeA.getId(), bengali.getId());

        changeRequestService.raise(employeeA.getId(), motherLanguageRequest(hindi.getId()));

        assertThat(employeeRepository.findById(employeeA.getId()).orElseThrow().getMotherLanguage().getId()).isEqualTo(bengali.getId());
    }

    @Test
    void raiseMotherLanguage_missingId_isRejected() {
        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), motherLanguageRequest(null)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }
}
