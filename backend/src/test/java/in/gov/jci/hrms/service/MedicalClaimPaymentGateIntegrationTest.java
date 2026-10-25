package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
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
 * MED-7/9: proves the DF/MD gate is enforced in the EXISTING, shared payment route
 * ({@code ClaimsBillWorkspaceService.decideMedicalClaimChannel}), not only in a parallel path -
 * a Finance-sanctioned medical bill without both decisions cannot become payment-ready.
 */
@SpringBootTest(properties = "hrms.medical.finance-department-code=FIN-MCPG")
@Transactional
class MedicalClaimPaymentGateIntegrationTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalClaimBillSectionService billSectionService;
    @Autowired private MedicalClaimFinanceService financeService;
    @Autowired private MedicalClaimAuthorityGateService gateService;
    @Autowired private ClaimsBillWorkspaceService claimsBillWorkspaceService;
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
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCPG", "Medical Claim Payment Gate Test Dept"));
        Department financeDept = departmentRepository.save(new Department("FIN-MCPG", "Finance Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Payment Gate Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCPG-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCPG1", "mcpg1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        hrChecker = employeeRepository.save(new Employee("EMP-MCPG-2", Salutation.MR, "HrChecker", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCPG2", "mcpg2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        finChecker = employeeRepository.save(new Employee("EMP-MCPG-3", Salutation.MR, "FinChecker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFMCPG3", "mcpg3@example.com", "9000000003",
                LocalDate.now().minusYears(5), department, designation));
        directorFinance = employeeRepository.save(new Employee("EMP-MCPG-4", Salutation.MR, "Director", "Finance", Gender.MALE,
                LocalDate.of(1980, 1, 1), MaritalStatus.SINGLE, "DDDDD4444D", "CPFMCPG4", "mcpg4@example.com", "9000000004",
                LocalDate.now().minusYears(10), financeDept, designation));
        managingDirector = employeeRepository.save(new Employee("EMP-MCPG-5", Salutation.MR, "Managing", "Director", Gender.MALE,
                LocalDate.of(1975, 1, 1), MaritalStatus.SINGLE, "EEEEE5555E", "CPFMCPG5", "mcpg5@example.com", "9000000005",
                LocalDate.now().minusYears(15), department, designation));

        PostMaster dfPost = postMasterRepository.save(new PostMaster("DF-POST-MCPG", "Director Finance", financeDept, designation, true));
        PostMaster mdPost = postMasterRepository.save(new PostMaster("MD-POST-MCPG", "Managing Director", department, designation, true));
        authorityConfigurationRepository.save(new PostAuthorityConfiguration(dfPost, PostAuthorityType.DIRECTOR,
                financeDept, null, null, null, LocalDate.of(2020, 1, 1), "MCPG test fixture", null, null, "SYSTEM_ADMIN"));
        authorityConfigurationRepository.save(new PostAuthorityConfiguration(mdPost, PostAuthorityType.HEAD_OF_ORGANISATION,
                null, null, null, null, LocalDate.of(2020, 1, 1), "MCPG test fixture", null, null, "SYSTEM_ADMIN"));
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
        financeService.sanction(claimId, finChecker.getId(), new BigDecimal("900"), BigDecimal.ZERO, BigDecimal.ZERO, "Sanctioned");
    }

    @Test
    void channelPickupIsBlockedUntilBothDfAndMdAreRecorded() {
        assertThatThrownBy(() -> claimsBillWorkspaceService.decideMedicalClaimChannel(claimId, PaymentChannel.SUPPLEMENTARY_BILL, finChecker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("MEDICAL_CLAIM_REQUIRES_DF_MD_APPROVAL");

        gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Concurred");
        assertThatThrownBy(() -> claimsBillWorkspaceService.decideMedicalClaimChannel(claimId, PaymentChannel.SUPPLEMENTARY_BILL, finChecker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("MEDICAL_CLAIM_REQUIRES_DF_MD_APPROVAL");

        gateService.managingDirectorDecision(claimId, managingDirector.getId(), true, "Approved");
        var claim = claimsBillWorkspaceService.decideMedicalClaimChannel(claimId, PaymentChannel.SUPPLEMENTARY_BILL, finChecker.getId());
        assertThat(claim.isPickedUpForPayment()).isTrue();
    }
}
