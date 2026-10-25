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

/** MED-10: read-only dashboard aggregation, including the DF/MD identity check for their own dashboards. */
@SpringBootTest(properties = "hrms.medical.finance-department-code=FIN-MCDASH")
@Transactional
class MedicalClaimDashboardServiceTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalClaimBillSectionService billSectionService;
    @Autowired private MedicalClaimFinanceService financeService;
    @Autowired private MedicalClaimAuthorityGateService gateService;
    @Autowired private MedicalClaimDashboardService dashboardService;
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
        Department department = departmentRepository.save(new Department("MCDASH", "Medical Claim Dashboard Test Dept"));
        Department financeDept = departmentRepository.save(new Department("FIN-MCDASH", "Finance Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Dashboard Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCDASH-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCDASH1", "mcdash1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        hrChecker = employeeRepository.save(new Employee("EMP-MCDASH-2", Salutation.MR, "HrChecker", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCDASH2", "mcdash2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        finChecker = employeeRepository.save(new Employee("EMP-MCDASH-3", Salutation.MR, "FinChecker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFMCDASH3", "mcdash3@example.com", "9000000003",
                LocalDate.now().minusYears(5), department, designation));
        directorFinance = employeeRepository.save(new Employee("EMP-MCDASH-4", Salutation.MR, "Director", "Finance", Gender.MALE,
                LocalDate.of(1980, 1, 1), MaritalStatus.SINGLE, "DDDDD4444D", "CPFMCDASH4", "mcdash4@example.com", "9000000004",
                LocalDate.now().minusYears(10), financeDept, designation));
        managingDirector = employeeRepository.save(new Employee("EMP-MCDASH-5", Salutation.MR, "Managing", "Director", Gender.MALE,
                LocalDate.of(1975, 1, 1), MaritalStatus.SINGLE, "EEEEE5555E", "CPFMCDASH5", "mcdash5@example.com", "9000000005",
                LocalDate.now().minusYears(15), department, designation));
        impostor = employeeRepository.save(new Employee("EMP-MCDASH-6", Salutation.MR, "Impostor", "Six", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "FFFFF6666F", "CPFMCDASH6", "mcdash6@example.com", "9000000006",
                LocalDate.now().minusYears(5), department, designation));

        PostMaster dfPost = postMasterRepository.save(new PostMaster("DF-POST-MCDASH", "Director Finance", financeDept, designation, true));
        PostMaster mdPost = postMasterRepository.save(new PostMaster("MD-POST-MCDASH", "Managing Director", department, designation, true));
        authorityConfigurationRepository.save(new PostAuthorityConfiguration(dfPost, PostAuthorityType.DIRECTOR,
                financeDept, null, null, null, LocalDate.of(2020, 1, 1), "MCDASH test fixture", null, null, "SYSTEM_ADMIN"));
        authorityConfigurationRepository.save(new PostAuthorityConfiguration(mdPost, PostAuthorityType.HEAD_OF_ORGANISATION,
                null, null, null, null, LocalDate.of(2020, 1, 1), "MCDASH test fixture", null, null, "SYSTEM_ADMIN"));
        incumbencyRepository.save(new PostIncumbency(dfPost, directorFinance, AssignmentType.SUBSTANTIVE, LocalDate.of(2020, 1, 1)));
        incumbencyRepository.save(new PostIncumbency(mdPost, managingDirector, AssignmentType.SUBSTANTIVE, LocalDate.of(2020, 1, 1)));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.CONSULTATION, null, "General consultation", "Demo Clinic",
                LocalDate.of(2026, 10, 1), new BigDecimal("1000"), null, null, null));
        submissionService.submit(claimId, employee.getEmployeeCode());
    }

    @Test
    void employeeDashboardCountsReflectCurrentStatus() {
        var dashboard = dashboardService.employeeDashboard(employee.getEmployeeCode());
        assertThat(dashboard.submittedCount()).isEqualTo(1);
        assertThat(dashboard.draftCount()).isEqualTo(0);
    }

    @Test
    void billSectionDashboardCountsPendingReceipt() {
        var dashboard = dashboardService.billSectionDashboard();
        assertThat(dashboard.pendingReceiptCount()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void directorFinanceDashboardIsRefusedToAnImpostor() {
        assertThatThrownBy(() -> gateService.requireCurrentDirectorFinance(impostor.getId()))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void directorFinanceDashboardListsAwaitingClaimsAfterSanction() {
        Long lineId = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode()).get(0).id();
        billSectionService.recordPhysicalReceipt(claimId, hrChecker.getId(), "RECEIVED", null);
        billSectionService.confirmCheckComplete(claimId, hrChecker.getId());
        billSectionService.overrideLine(claimId, lineId, hrChecker.getId(), new BigDecimal("900"), "Within policy");
        billSectionService.forwardToFinance(claimId, hrChecker.getId(), "Cleared");
        financeService.sanction(claimId, finChecker.getId(), new BigDecimal("900"), BigDecimal.ZERO, BigDecimal.ZERO, "Sanctioned");

        gateService.requireCurrentDirectorFinance(directorFinance.getId());
        var dfDashboard = dashboardService.directorFinanceDashboard();
        assertThat(dfDashboard.awaitingClaimIds()).contains(claimId);

        gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Concurred");
        gateService.requireCurrentManagingDirector(managingDirector.getId());
        var mdDashboard = dashboardService.managingDirectorDashboard();
        assertThat(mdDashboard.awaitingClaimIds()).contains(claimId);

        gateService.managingDirectorDecision(claimId, managingDirector.getId(), true, "Approved");
        var mdDashboardAfter = dashboardService.managingDirectorDashboard();
        assertThat(mdDashboardAfter.awaitingClaimIds()).doesNotContain(claimId);
        assertThat(mdDashboardAfter.approvedInCurrentCycleCount()).isGreaterThanOrEqualTo(1);
    }
}
