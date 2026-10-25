package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimAdmissibilityLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimBillSectionDetailResponse;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalPhysicalBillStatus;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** MED-5: Bill Section physical-receipt custody + per-line HR override + forward to Finance. */
@SpringBootTest
@Transactional
class MedicalClaimBillSectionServiceTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalClaimBillSectionService billSectionService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;
    private Employee hrMaker;
    private Employee hrChecker;
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCBS", "Medical Claim Bill Section Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Bill Section Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCBS-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCBS1", "mcbs1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        hrMaker = employeeRepository.save(new Employee("EMP-MCBS-2", Salutation.MR, "HrMaker", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCBS2", "mcbs2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        hrChecker = employeeRepository.save(new Employee("EMP-MCBS-3", Salutation.MR, "HrChecker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFMCBS3", "mcbs3@example.com", "9000000003",
                LocalDate.now().minusYears(5), department, designation));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.CONSULTATION, null, "General consultation", "Demo Clinic",
                LocalDate.of(2026, 10, 1), new BigDecimal("1000"), null, null, null));
        submissionService.submit(claimId, employee.getEmployeeCode());
    }

    private Long firstLineId() {
        return submissionService.latestAdmissibility(claimId, employee.getEmployeeCode()).get(0).id();
    }

    @Test
    void workspaceListsOnlySubmittedClaims() {
        assertThat(billSectionService.listWorkspace()).extracting(i -> i.id()).contains(claimId);
    }

    @Test
    void makerRecordsReceivedAndCannotRecordAgainWithoutRevoke() {
        MedicalClaimBillSectionDetailResponse detail = billSectionService.recordPhysicalReceipt(
                claimId, hrMaker.getId(), "RECEIVED", "Packet received intact");
        assertThat(detail.physicalBillStatus()).isEqualTo(MedicalPhysicalBillStatus.RECEIVED);

        assertThatThrownBy(() -> billSectionService.recordPhysicalReceipt(claimId, hrMaker.getId(), "RECEIVED", null))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void revokeRequiresReasonAndResetsToPending() {
        billSectionService.recordPhysicalReceipt(claimId, hrMaker.getId(), "RECEIVED", null);

        assertThatThrownBy(() -> billSectionService.revokePhysicalReceipt(claimId, hrChecker.getId(), " "))
                .isInstanceOf(BusinessRuleViolationException.class);

        MedicalClaimBillSectionDetailResponse detail = billSectionService.revokePhysicalReceipt(
                claimId, hrChecker.getId(), "Wrong claim pulled up");
        assertThat(detail.physicalBillStatus()).isEqualTo(MedicalPhysicalBillStatus.PENDING);
    }

    @Test
    void confirmCheckCompleteRequiresReceivedFirst() {
        assertThatThrownBy(() -> billSectionService.confirmCheckComplete(claimId, hrChecker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class);

        billSectionService.recordPhysicalReceipt(claimId, hrMaker.getId(), "RECEIVED", null);
        MedicalClaimBillSectionDetailResponse detail = billSectionService.confirmCheckComplete(claimId, hrChecker.getId());
        assertThat(detail.physicalBillCheckCompletedAt()).isNotNull();
    }

    @Test
    void overrideCanExceedNothingButTheClaimedAmountNeverTheCeiling() {
        Long lineId = firstLineId();

        assertThatThrownBy(() -> billSectionService.overrideLine(claimId, lineId, hrChecker.getId(), new BigDecimal("1500"), "too high"))
                .isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> billSectionService.overrideLine(claimId, lineId, hrChecker.getId(), new BigDecimal("-1"), "negative"))
                .isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> billSectionService.overrideLine(claimId, lineId, hrChecker.getId(), new BigDecimal("500"), " "))
                .isInstanceOf(BusinessRuleViolationException.class);

        MedicalClaimBillSectionDetailResponse detail = billSectionService.overrideLine(
                claimId, lineId, hrChecker.getId(), new BigDecimal("800"), "Exceptional approval - genuine emergency consultation");
        MedicalClaimAdmissibilityLineResponse line = detail.admissibilityLines().get(0);
        assertThat(line.hrAllowedAmount()).isEqualByComparingTo("800");
        assertThat(line.hrDecisionReason()).contains("Exceptional approval");
    }

    @Test
    void forwardToFinanceRequiresReceiptCheckCompleteAndEveryLineDecided() {
        Long lineId = firstLineId();
        assertThatThrownBy(() -> billSectionService.forwardToFinance(claimId, hrChecker.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class);

        billSectionService.recordPhysicalReceipt(claimId, hrMaker.getId(), "RECEIVED", null);
        assertThatThrownBy(() -> billSectionService.forwardToFinance(claimId, hrChecker.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("document check");

        billSectionService.confirmCheckComplete(claimId, hrChecker.getId());
        assertThatThrownBy(() -> billSectionService.forwardToFinance(claimId, hrChecker.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("HR-allowed-amount");

        billSectionService.overrideLine(claimId, lineId, hrChecker.getId(), new BigDecimal("900"), "Within policy");
        MedicalClaimBillSectionDetailResponse detail = billSectionService.forwardToFinance(claimId, hrChecker.getId(), "Cleared");
        assertThat(detail.status()).isEqualTo(ReimbursementClaimStatus.VERIFIED_BY_HR);
        assertThat(detail.totalAllowedAmount()).isEqualByComparingTo("900");
    }

    @Test
    void returnToEmployeeRequiresReasonAndResetsToDraft() {
        assertThatThrownBy(() -> billSectionService.returnToEmployee(claimId, hrChecker.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class);

        MedicalClaimBillSectionDetailResponse detail = billSectionService.returnToEmployee(
                claimId, hrChecker.getId(), "Discharge summary missing");
        assertThat(detail.status()).isEqualTo(ReimbursementClaimStatus.DRAFT);
        assertThat(detail.physicalBillStatus()).isEqualTo(MedicalPhysicalBillStatus.PENDING);
    }

    @Test
    void rejectRequiresReasonAndSetsTerminalStatus() {
        assertThatThrownBy(() -> billSectionService.reject(claimId, hrChecker.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class);

        MedicalClaimBillSectionDetailResponse detail = billSectionService.reject(claimId, hrChecker.getId(), "Not admissible");
        assertThat(detail.status()).isEqualTo(ReimbursementClaimStatus.REJECTED);
    }

    @Test
    void historyRecordsEveryAction() {
        billSectionService.recordPhysicalReceipt(claimId, hrMaker.getId(), "RECEIVED", null);
        billSectionService.confirmCheckComplete(claimId, hrChecker.getId());

        List<?> history = billSectionService.history(claimId);
        assertThat(history).hasSize(2);
    }
}
