package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimAdmissibilityLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalRateMasterRequest;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalAdmissibilityStatus;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** MED-4: joins the frozen bill against MED-1 rate masters at submission time. */
@SpringBootTest
@Transactional
class MedicalClaimAdmissibilityServiceTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalRateMasterService rateMasterService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleMasterRepository;

    private Employee employee;
    private Employee rateMaker;
    private Employee rateChecker;
    private GradeScaleMaster scale;
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCAT", "Medical Claim Admissibility Test Dept"));
        scale = gradeScaleMasterRepository.save(new GradeScaleMaster("E2-MCAT", Cadre.EXECUTIVE, 999, false,
                new BigDecimal("50000"), new BigDecimal("90000")));
        Designation designation = designationRepository.save(new Designation("Medical Claim Admissibility Test Officer"));
        designation.setGradeScale(scale);
        designationRepository.save(designation);

        employee = employeeRepository.save(new Employee("EMP-MCAT-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCAT1", "mcat1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        rateMaker = employeeRepository.save(new Employee("EMP-MCAT-2", Salutation.MR, "Maker", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCAT2", "mcat2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        rateChecker = employeeRepository.save(new Employee("EMP-MCAT-3", Salutation.MR, "Checker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFMCAT3", "mcat3@example.com", "9000000003",
                LocalDate.now().minusYears(5), department, designation));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
    }

    private void approveRate(String itemCode, Long gradeScaleId, BigDecimal amount) {
        approveRate(itemCode, gradeScaleId, amount, LocalDate.of(2026, 4, 1), null);
    }

    private void approveRate(String itemCode, Long gradeScaleId, BigDecimal amount, LocalDate effectiveFrom, LocalDate effectiveTo) {
        var created = rateMasterService.submit(new MedicalRateMasterRequest(MedicalRateCategory.INVESTIGATION, itemCode,
                "MRI Brain", gradeScaleId, "PER_TEST", amount, null, null, null,
                "JCI Medical Book New Rate 2025 - Annex - A & B.pdf", "12", null, effectiveFrom, effectiveTo), rateMaker.getId());
        rateMasterService.approve(created.id(), "ok", rateChecker.getId());
    }

    private void addLine(String itemCode, BigDecimal claimed, BigDecimal quantity) {
        addLine(itemCode, claimed, quantity, LocalDate.of(2026, 10, 1));
    }

    private void addLine(String itemCode, BigDecimal claimed, BigDecimal quantity, LocalDate serviceDate) {
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.INVESTIGATION, itemCode, "MRI Brain", "Demo Clinic",
                serviceDate, claimed, quantity, "TEST", null));
    }

    @Test
    void matchesGradeSpecificRateAndAllowsWithinCeiling() {
        approveRate("MRI_BRAIN", scale.getId(), new BigDecimal("5000"));
        addLine("MRI_BRAIN", new BigDecimal("4000"), BigDecimal.ONE);
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.MATCHED);
        assertThat(lines.get(0).ceilingAmount()).isEqualByComparingTo("5000");
        assertThat(lines.get(0).allowedAmount()).isEqualByComparingTo("4000");
        assertThat(lines.get(0).disallowedAmount()).isEqualByComparingTo("0");
        assertThat(lines.get(0).reasonCode()).isEqualTo("WITHIN_CEILING");
    }

    @Test
    void disallowsAmountExceedingCeilingWithoutInventingOverride() {
        approveRate("MRI_BRAIN", scale.getId(), new BigDecimal("5000"));
        addLine("MRI_BRAIN", new BigDecimal("7000"), BigDecimal.ONE);
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).allowedAmount()).isEqualByComparingTo("5000");
        assertThat(lines.get(0).disallowedAmount()).isEqualByComparingTo("2000");
        assertThat(lines.get(0).reasonCode()).isEqualTo("EXCEEDS_RATE_CEILING");
    }

    @Test
    void appliesQuantityToTheCeiling() {
        approveRate("MRI_BRAIN", scale.getId(), new BigDecimal("1000"));
        addLine("MRI_BRAIN", new BigDecimal("2500"), new BigDecimal("3"));
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).ceilingAmount()).isEqualByComparingTo("3000");
        assertThat(lines.get(0).allowedAmount()).isEqualByComparingTo("2500");
    }

    @Test
    void noItemCodeIsLeftUnresolvedRatherThanGuessed() {
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.CONSULTATION, null, "General consultation", "Demo Clinic",
                LocalDate.of(2026, 10, 1), new BigDecimal("500"), null, null, null));
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.UNRESOLVED_NO_ITEM_CODE);
        assertThat(lines.get(0).allowedAmount()).isNull();
        assertThat(lines.get(0).ceilingAmount()).isNull();
    }

    @Test
    void noActiveRateMasterLeavesLineUnmatchedRatherThanZeroingIt() {
        addLine("CBC_TEST", new BigDecimal("300"), BigDecimal.ONE);
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.NO_RATE_MASTER_MATCH);
        assertThat(lines.get(0).allowedAmount()).isNull();
    }

    @Test
    void ungradedRateAppliesWhenNoGradeSpecificRowExists() {
        approveRate("SPECTACLES_CEILING", null, new BigDecimal("3000"));
        addLine("SPECTACLES_CEILING", new BigDecimal("2000"), BigDecimal.ONE);
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.MATCHED);
        assertThat(lines.get(0).allowedAmount()).isEqualByComparingTo("2000");
    }

    // ---- Part A independent verification regression tests (V261) ----

    @Test
    void aRateNotYetEffectiveOnTheServiceDateIsNotMatched() {
        // Approved today but does not take effect until 2027 - a claim for a 2026 service date must not match it.
        approveRate("MRI_BRAIN", scale.getId(), new BigDecimal("5000"), LocalDate.of(2027, 1, 1), null);
        addLine("MRI_BRAIN", new BigDecimal("4000"), BigDecimal.ONE, LocalDate.of(2026, 10, 1));
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.NO_RATE_MASTER_MATCH);
        assertThat(lines.get(0).allowedAmount()).isNull();
    }

    @Test
    void anExpiredRateIsNotMatchedAgainstALaterServiceDate() {
        approveRate("MRI_BRAIN", scale.getId(), new BigDecimal("5000"), LocalDate.of(2020, 1, 1), LocalDate.of(2025, 12, 31));
        addLine("MRI_BRAIN", new BigDecimal("4000"), BigDecimal.ONE, LocalDate.of(2026, 10, 1));
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.NO_RATE_MASTER_MATCH);
    }

    @Test
    void aRateStillWithinItsEffectiveWindowStillMatchesCorrectly() {
        approveRate("MRI_BRAIN", scale.getId(), new BigDecimal("5000"), LocalDate.of(2020, 1, 1), LocalDate.of(2030, 12, 31));
        addLine("MRI_BRAIN", new BigDecimal("4000"), BigDecimal.ONE, LocalDate.of(2026, 10, 1));
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.MATCHED);
        assertThat(lines.get(0).allowedAmount()).isEqualByComparingTo("4000");
    }

    @Test
    void noServiceDateIsLeftUnresolvedRatherThanMatchedAgainstToday() {
        approveRate("MRI_BRAIN", scale.getId(), new BigDecimal("5000"));
        billLineService.add(claimId, employee.getEmployeeCode(), new MedicalClaimBillLineRequest(
                MedicalRateCategory.INVESTIGATION, "MRI_BRAIN", "MRI Brain", "Demo Clinic",
                null, new BigDecimal("4000"), BigDecimal.ONE, "TEST", null));
        submissionService.submit(claimId, employee.getEmployeeCode());

        List<MedicalClaimAdmissibilityLineResponse> lines = submissionService.latestAdmissibility(claimId, employee.getEmployeeCode());
        assertThat(lines.get(0).status()).isEqualTo(MedicalAdmissibilityStatus.UNRESOLVED_NO_SERVICE_DATE);
        assertThat(lines.get(0).allowedAmount()).isNull();
    }
}
