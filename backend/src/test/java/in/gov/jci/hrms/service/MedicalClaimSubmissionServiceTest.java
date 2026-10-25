package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.dto.MedicalClaimSubmissionResponse;
import in.gov.jci.hrms.dto.MedicalClaimTreatmentEpisodeRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalClaimSubmission;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionArtifactRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MED-3: submit() freezes the bill into a versioned {@code MedicalClaimSubmission}; the printable
 * JCI-format claim (MedicalClaimPrintService) renders only that frozen version.
 */
@SpringBootTest
@Transactional
class MedicalClaimSubmissionServiceTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalClaimPrintService printService;
    @Autowired private MedicalClaimRepository claimRepository;
    @Autowired private MedicalClaimSubmissionArtifactRepository artifactRepository;
    @Autowired private MedicalClaimSubmissionRepository submissionRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;
    private Employee otherEmployee;
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCST", "Medical Claim Submission Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Submission Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCST-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCST1", "mcst1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        otherEmployee = employeeRepository.save(new Employee("EMP-MCST-2", Salutation.MR, "Claimant", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCST2", "mcst2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
    }

    private void addLine(BigDecimal amount) {
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.CONSULTATION, "CONS-GEN", "Consultation", "Demo Clinic",
                LocalDate.of(2026, 10, 1), amount, BigDecimal.ONE, "VISIT", null));
    }

    @Test
    void submitWithNoBillLinesIsRejected() {
        assertThatThrownBy(() -> submissionService.submit(claimId, employee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("no bill lines");
    }

    @Test
    void submitFreezesVersionOneAndAdvancesStatus() {
        addLine(new BigDecimal("500"));
        addLine(new BigDecimal("300"));

        MedicalClaimSubmissionResponse submission = submissionService.submit(claimId, employee.getEmployeeCode());

        assertThat(submission.version()).isEqualTo(1);
        assertThat(submission.totalClaimedAmount()).isEqualByComparingTo("800");

        MedicalClaimResponse claim = portalService.getOwn(claimId, employee.getEmployeeCode());
        assertThat(claim.status()).isEqualTo(ReimbursementClaimStatus.SUBMITTED);
        assertThat(claim.currentVersion()).isEqualTo(1);
    }

    @Test
    void anotherEmployeeCannotSubmitSomeoneElsesClaim() {
        addLine(new BigDecimal("500"));
        assertThatThrownBy(() -> submissionService.submit(claimId, otherEmployee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void cannotSubmitAgainWhileAlreadySubmitted() {
        addLine(new BigDecimal("500"));
        submissionService.submit(claimId, employee.getEmployeeCode());

        assertThatThrownBy(() -> submissionService.submit(claimId, employee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited while it is SUBMITTED");
    }

    @Test
    void resubmissionAfterAReturnToDraftCreatesVersionTwoWithoutErasingVersionOne() {
        addLine(new BigDecimal("500"));
        submissionService.submit(claimId, employee.getEmployeeCode());

        // Simulates the MED-5 "return for correction" transition not yet built - re-opens the claim
        // for edits so this test can prove submit() keeps incrementing the version rather than
        // overwriting history, independent of which future phase actually flips the status.
        in.gov.jci.hrms.entity.MedicalClaim claim = claimRepository.findById(claimId).orElseThrow();
        claim.setStatus(ReimbursementClaimStatus.DRAFT);
        claimRepository.save(claim);
        addLine(new BigDecimal("150"));

        MedicalClaimSubmissionResponse second = submissionService.submit(claimId, employee.getEmployeeCode());

        assertThat(second.version()).isEqualTo(2);
        assertThat(second.totalClaimedAmount()).isEqualByComparingTo("650");
        List<MedicalClaimSubmissionResponse> history = submissionService.history(claimId, employee.getEmployeeCode());
        assertThat(history).hasSize(2);
        assertThat(history.get(0).version()).isEqualTo(2);
        assertThat(history.get(1).version()).isEqualTo(1);
        assertThat(history.get(1).totalClaimedAmount()).isEqualByComparingTo("500");
    }

    // ---- Part A independent verification regression test ----

    @Test
    void submissionFreezesTreatmentAndBeneficiaryContextIndependentlyOfLaterLiveEdits() {
        portalService.updateTreatmentEpisode(claimId, employee.getEmployeeCode(),
                new MedicalClaimTreatmentEpisodeRequest("Original illness description", "Kolkata",
                        LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 10), false));
        addLine(new BigDecimal("500"));
        submissionService.submit(claimId, employee.getEmployeeCode());

        // Simulates a MED-5 return to DRAFT, followed by the employee editing the treatment text
        // before resubmitting - version 1's frozen snapshot must NOT reflect this later edit.
        in.gov.jci.hrms.entity.MedicalClaim claim = claimRepository.findById(claimId).orElseThrow();
        claim.setStatus(ReimbursementClaimStatus.DRAFT);
        claimRepository.save(claim);
        portalService.updateTreatmentEpisode(claimId, employee.getEmployeeCode(),
                new MedicalClaimTreatmentEpisodeRequest("Edited after return - should not leak into v1", "Mumbai",
                        LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 20), true));
        submissionService.submit(claimId, employee.getEmployeeCode());

        MedicalClaimSubmission v1 = submissionRepository.findByClaim_IdAndVersion(claimId, 1).orElseThrow();
        MedicalClaimSubmission v2 = submissionRepository.findByClaim_IdAndVersion(claimId, 2).orElseThrow();

        assertThat(v1.getTreatmentDescription()).isEqualTo("Original illness description");
        assertThat(v1.getIllnessLocation()).isEqualTo("Kolkata");
        assertThat(v1.isContinuingTreatment()).isFalse();
        assertThat(v2.getTreatmentDescription()).isEqualTo("Edited after return - should not leak into v1");
        assertThat(v2.getIllnessLocation()).isEqualTo("Mumbai");
        assertThat(v2.isContinuingTreatment()).isTrue();

        // The live claim's CURRENT fields equal v2's - proving v1 is not merely "whatever happened
        // to be true when read", but independently immutable storage.
        assertThat(claimRepository.findById(claimId).orElseThrow().getTreatmentDescription())
                .isEqualTo(v2.getTreatmentDescription()).isNotEqualTo(v1.getTreatmentDescription());
    }

    @Test
    void aSpecificHistoricalVersionCanBeDownloadedAfterANewerVersionExists() {
        addLine(new BigDecimal("500"));
        submissionService.submit(claimId, employee.getEmployeeCode());
        in.gov.jci.hrms.entity.MedicalClaim claim = claimRepository.findById(claimId).orElseThrow();
        claim.setStatus(ReimbursementClaimStatus.DRAFT);
        claimRepository.save(claim);
        addLine(new BigDecimal("50"));
        submissionService.submit(claimId, employee.getEmployeeCode());

        byte[] v1Pdf = printService.downloadVersion(claimId, 1, employee.getEmployeeCode(), "tester");
        byte[] v2Pdf = printService.downloadVersion(claimId, 2, employee.getEmployeeCode(), "tester");
        assertThat(v1Pdf).isNotEmpty();
        assertThat(v2Pdf).isNotEmpty();
        assertThat(v1Pdf).isNotEqualTo(v2Pdf);

        assertThatThrownBy(() -> printService.downloadVersion(claimId, 99, employee.getEmployeeCode(), "tester"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void printBeforeSubmissionIsRejected() {
        addLine(new BigDecimal("500"));
        assertThatThrownBy(() -> printService.download(claimId, employee.getEmployeeCode(), "tester"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("available only after submission");
    }

    @Test
    void anotherEmployeeCannotPrintSomeoneElsesClaim() {
        addLine(new BigDecimal("500"));
        submissionService.submit(claimId, employee.getEmployeeCode());
        assertThatThrownBy(() -> printService.download(claimId, otherEmployee.getEmployeeCode(), "tester"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void printAfterSubmissionRendersAPdfAndRecordsAnAuditedArtifact() {
        addLine(new BigDecimal("500"));
        submissionService.submit(claimId, employee.getEmployeeCode());

        byte[] pdf = printService.download(claimId, employee.getEmployeeCode(), "tester");

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(artifactRepository.count()).isEqualTo(1);
    }
}
