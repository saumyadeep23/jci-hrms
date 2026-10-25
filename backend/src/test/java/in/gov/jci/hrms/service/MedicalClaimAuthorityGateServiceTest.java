package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimAuthorityDecisionResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecisionType;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MED-7: Director Finance concurrence + Managing Director approval, resolved via the real
 * POST-08 PostAuthorityResolver (not a flat RBAC role) - an employee who merely holds a Finance
 * role but is NOT the resolved post holder must be refused.
 */
@SpringBootTest(properties = "hrms.medical.finance-department-code=FIN-MCAG")
@Transactional
class MedicalClaimAuthorityGateServiceTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalClaimBillSectionService billSectionService;
    @Autowired private MedicalClaimFinanceService financeService;
    @Autowired private MedicalClaimAuthorityGateService gateService;
    @Autowired private MedicalClaimRepository claimRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private PostAuthorityConfigurationRepository authorityConfigurationRepository;
    @Autowired private PostIncumbencyRepository incumbencyRepository;

    private Employee employee;
    private Employee hrChecker;
    private Employee finChecker;
    private Employee directorFinance;
    private Employee managingDirector;
    private Employee impostor;
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCAG", "Medical Claim Authority Gate Test Dept"));
        Department financeDept = departmentRepository.save(new Department("FIN-MCAG", "Finance Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Authority Gate Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCAG-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCAG1", "mcag1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        hrChecker = employeeRepository.save(new Employee("EMP-MCAG-2", Salutation.MR, "HrChecker", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCAG2", "mcag2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        finChecker = employeeRepository.save(new Employee("EMP-MCAG-3", Salutation.MR, "FinChecker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFMCAG3", "mcag3@example.com", "9000000003",
                LocalDate.now().minusYears(5), department, designation));
        directorFinance = employeeRepository.save(new Employee("EMP-MCAG-4", Salutation.MR, "Director", "Finance", Gender.MALE,
                LocalDate.of(1980, 1, 1), MaritalStatus.SINGLE, "DDDDD4444D", "CPFMCAG4", "mcag4@example.com", "9000000004",
                LocalDate.now().minusYears(10), financeDept, designation));
        managingDirector = employeeRepository.save(new Employee("EMP-MCAG-5", Salutation.MR, "Managing", "Director", Gender.MALE,
                LocalDate.of(1975, 1, 1), MaritalStatus.SINGLE, "EEEEE5555E", "CPFMCAG5", "mcag5@example.com", "9000000005",
                LocalDate.now().minusYears(15), department, designation));
        impostor = employeeRepository.save(new Employee("EMP-MCAG-6", Salutation.MR, "Impostor", "Six", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "FFFFF6666F", "CPFMCAG6", "mcag6@example.com", "9000000006",
                LocalDate.now().minusYears(5), department, designation));

        PostMaster dfPost = postMasterRepository.save(new PostMaster("DF-POST-MCAG", "Director Finance", financeDept, designation, true));
        PostMaster mdPost = postMasterRepository.save(new PostMaster("MD-POST-MCAG", "Managing Director", department, designation, true));

        authorityConfigurationRepository.save(new PostAuthorityConfiguration(dfPost, PostAuthorityType.DIRECTOR,
                financeDept, null, null, null, LocalDate.of(2020, 1, 1), "MCAG test fixture", null, null, "SYSTEM_ADMIN"));
        authorityConfigurationRepository.save(new PostAuthorityConfiguration(mdPost, PostAuthorityType.HEAD_OF_ORGANISATION,
                null, null, null, null, LocalDate.of(2020, 1, 1), "MCAG test fixture", null, null, "SYSTEM_ADMIN"));

        incumbencyRepository.save(new PostIncumbency(dfPost, directorFinance, AssignmentType.SUBSTANTIVE, LocalDate.of(2020, 1, 1)));
        incumbencyRepository.save(new PostIncumbency(mdPost, managingDirector, AssignmentType.SUBSTANTIVE, LocalDate.of(2020, 1, 1)));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.CONSULTATION, null, "General consultation", "Demo Clinic",
                LocalDate.of(2026, 10, 1), new BigDecimal("1000"), null, null, null));
        submissionService.submit(claimId, employee.getEmployeeCode());
        Long lineId = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode()).get(0).id();
        billSectionService.recordPhysicalReceipt(claimId, hrChecker.getId(), "RECEIVED", null);
        billSectionService.confirmCheckComplete(claimId, hrChecker.getId());
        billSectionService.overrideLine(claimId, lineId, hrChecker.getId(), new BigDecimal("900"), "Within policy");
        billSectionService.forwardToFinance(claimId, hrChecker.getId(), "Cleared");
        financeService.sanction(claimId, finChecker.getId(), new BigDecimal("900"), new BigDecimal("90"), BigDecimal.ZERO, "Sanctioned");
    }

    @Test
    void onlyTheResolvedDirectorFinanceMayConcur() {
        assertThatThrownBy(() -> gateService.directorFinanceDecision(claimId, impostor.getId(), true, "I approve"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Director Finance");
    }

    @Test
    void managingDirectorCannotApproveBeforeDirectorFinanceConcurrence() {
        assertThatThrownBy(() -> gateService.managingDirectorDecision(claimId, managingDirector.getId(), true, "I approve"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("before Director Finance concurrence");
    }

    @Test
    void fullConcurrenceThenApprovalMakesTheClaimPaymentReady() {
        gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Concurred");
        MedicalClaimAuthorityDecisionResponse approval = gateService.managingDirectorDecision(
                claimId, managingDirector.getId(), true, "Approved");

        assertThat(approval.decisionType()).isEqualTo(MedicalClaimAuthorityDecisionType.MD_APPROVAL);
        assertThat(approval.cutoffCycleYear()).isNotNull();

        MedicalClaim claim = claimRepository.findById(claimId).orElseThrow();
        assertThat(claim.isPaymentReadyFromAuthorityGate()).isTrue();
        assertThat(claim.getCutoffCycleYear()).isEqualTo(approval.cutoffCycleYear());
    }

    @Test
    void sameAuthorityCannotDecideTwiceOnTheSameSanction() {
        gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Concurred");

        assertThatThrownBy(() -> gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Again"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("already decided");
    }

    @Test
    void aResanctionResetsTheGateAndRequiresRenewal() {
        gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Concurred");
        gateService.managingDirectorDecision(claimId, managingDirector.getId(), true, "Approved");

        // A same-version correction: Finance re-sanctions directly (no new submission, no Bill
        // Section round-trip) - still a material revision that must reset the gate.
        financeService.sanction(claimId, finChecker.getId(), new BigDecimal("900"), new BigDecimal("50"), BigDecimal.ZERO, "Re-sanctioned");

        MedicalClaim claim = claimRepository.findById(claimId).orElseThrow();
        assertThat(claim.isPaymentReadyFromAuthorityGate()).isFalse();
        assertThat(claim.getStatus()).isEqualTo(ReimbursementClaimStatus.APPROVED_BY_FINANCE);

        // The new sanction needs its OWN fresh DF+MD pair - the earlier ones do not carry over.
        gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Concurred again");
        gateService.managingDirectorDecision(claimId, managingDirector.getId(), true, "Approved again");
        assertThat(claimRepository.findById(claimId).orElseThrow().isPaymentReadyFromAuthorityGate()).isTrue();
    }
}
