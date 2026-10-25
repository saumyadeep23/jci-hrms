package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimFinanceDetailResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalFinanceBillStatus;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** MED-6: Finance examination/sanction - gross/TDS/advance/net kept separately, no invented tax rate. */
@SpringBootTest
@Transactional
class MedicalClaimFinanceServiceTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalClaimBillSectionService billSectionService;
    @Autowired private MedicalClaimFinanceService financeService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;
    private Employee hrChecker;
    private Employee finMaker;
    private Employee finChecker;
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCFS", "Medical Claim Finance Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Finance Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCFS-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCFS1", "mcfs1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        hrChecker = employeeRepository.save(new Employee("EMP-MCFS-2", Salutation.MR, "HrChecker", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCFS2", "mcfs2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        finMaker = employeeRepository.save(new Employee("EMP-MCFS-3", Salutation.MR, "FinMaker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFMCFS3", "mcfs3@example.com", "9000000003",
                LocalDate.now().minusYears(5), department, designation));
        finChecker = employeeRepository.save(new Employee("EMP-MCFS-4", Salutation.MR, "FinChecker", "Four", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "DDDDD4444D", "CPFMCFS4", "mcfs4@example.com", "9000000004",
                LocalDate.now().minusYears(5), department, designation));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.CONSULTATION, null, "General consultation", "Demo Clinic",
                LocalDate.of(2026, 10, 1), new BigDecimal("1000"), null, null, null));
        submissionService.submit(claimId, employee.getEmployeeCode());
    }

    /** Drives the claim through MED-5 so it reaches VERIFIED_BY_HR, ready for Finance. */
    private void advanceToVerifiedByHr(BigDecimal hrAllowed) {
        Long lineId = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode()).get(0).id();
        billSectionService.recordPhysicalReceipt(claimId, hrChecker.getId(), "RECEIVED", null);
        billSectionService.confirmCheckComplete(claimId, hrChecker.getId());
        billSectionService.overrideLine(claimId, lineId, hrChecker.getId(), hrAllowed, "Within policy");
        billSectionService.forwardToFinance(claimId, hrChecker.getId(), "Cleared");
    }

    @Test
    void financeActionsAreRejectedBeforeBillSectionForwards() {
        assertThatThrownBy(() -> financeService.examine(claimId, finMaker.getId(), "note"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void examineSetsUnderExaminationWithoutChangingOverallStatus() {
        advanceToVerifiedByHr(new BigDecimal("900"));
        MedicalClaimFinanceDetailResponse detail = financeService.examine(claimId, finMaker.getId(), "Looks fine, checking documents");
        assertThat(detail.financeBillStatus()).isEqualTo(MedicalFinanceBillStatus.UNDER_EXAMINATION);
        assertThat(detail.status()).isEqualTo(ReimbursementClaimStatus.VERIFIED_BY_HR);
    }

    @Test
    void sanctionCannotExceedHrAllowedAmount() {
        advanceToVerifiedByHr(new BigDecimal("900"));
        assertThatThrownBy(() -> financeService.sanction(claimId, finChecker.getId(), new BigDecimal("950"), null, null, "ok"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("HR-allowed amount");
    }

    @Test
    void sanctionComputesNetFromGrossTdsAndAdvanceNeverInventingATaxRate() {
        advanceToVerifiedByHr(new BigDecimal("900"));
        MedicalClaimFinanceDetailResponse detail = financeService.sanction(
                claimId, finChecker.getId(), new BigDecimal("900"), new BigDecimal("90"), new BigDecimal("100"), "Sanctioned");

        assertThat(detail.status()).isEqualTo(ReimbursementClaimStatus.APPROVED_BY_FINANCE);
        assertThat(detail.latestSanction().grossSanctionedAmount()).isEqualByComparingTo("900");
        assertThat(detail.latestSanction().tdsAmount()).isEqualByComparingTo("90");
        assertThat(detail.latestSanction().advanceAdjustmentAmount()).isEqualByComparingTo("100");
        assertThat(detail.latestSanction().netPayableAmount()).isEqualByComparingTo("710");
    }

    @Test
    void tdsAndAdvanceCannotTogetherExceedGross() {
        advanceToVerifiedByHr(new BigDecimal("900"));
        assertThatThrownBy(() -> financeService.sanction(
                claimId, finChecker.getId(), new BigDecimal("900"), new BigDecimal("600"), new BigDecimal("500"), "ok"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void returnToBillSectionMakesClaimReappearInBillSectionWorkspace() {
        advanceToVerifiedByHr(new BigDecimal("900"));
        financeService.returnToBillSection(claimId, finChecker.getId(), "Need updated TDS certificate");

        assertThat(billSectionService.listWorkspace()).extracting(i -> i.id()).contains(claimId);
    }

    @Test
    void billSectionCanReforwardAfterFinanceReturn() {
        advanceToVerifiedByHr(new BigDecimal("900"));
        financeService.returnToBillSection(claimId, finChecker.getId(), "Need updated TDS certificate");

        var detail = billSectionService.forwardToFinance(claimId, hrChecker.getId(), "Re-forwarded with certificate");
        assertThat(detail.status()).isEqualTo(ReimbursementClaimStatus.VERIFIED_BY_HR);
    }

    @Test
    void financeRejectRequiresReasonAndSetsTerminalStatus() {
        advanceToVerifiedByHr(new BigDecimal("900"));
        assertThatThrownBy(() -> financeService.reject(claimId, finChecker.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class);

        MedicalClaimFinanceDetailResponse detail = financeService.reject(claimId, finChecker.getId(), "Not admissible");
        assertThat(detail.status()).isEqualTo(ReimbursementClaimStatus.REJECTED);
    }
}
