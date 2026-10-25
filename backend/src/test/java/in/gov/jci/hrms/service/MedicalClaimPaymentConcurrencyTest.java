package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalClaim;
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
import in.gov.jci.hrms.repository.MedicalClaimActionRepository;
import in.gov.jci.hrms.repository.MedicalClaimAdmissibilityLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimAuthorityDecisionRepository;
import in.gov.jci.hrms.repository.MedicalClaimBillLineDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimBillLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimFinanceSanctionRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionRepository;
import in.gov.jci.hrms.repository.MedicalInvoiceIdentityRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Part A independent verification: a REAL, genuinely concurrent (two OS threads, two separate
 * transactions/connections) race on {@code ClaimsBillWorkspaceService.decideMedicalClaimChannel}
 * for the SAME payment-ready medical claim - one caller requests SALARY_BATCH, the other
 * SUPPLEMENTARY_BILL. Before the fix (plain {@code findById}, no lock), both could read
 * pickedUpForPayment=false before either committed, producing an inconsistent final state (a
 * supplementary bill reserved by one, but paymentChannel overwritten to SALARY_BATCH by the
 * other's last-write-wins race). Deliberately NOT @Transactional at the class level - see
 * CpfLoanConcurrencyTest's own javadoc for why a shared test transaction cannot be used here.
 */
@SpringBootTest(properties = "hrms.medical.finance-department-code=FIN-MCPC")
class MedicalClaimPaymentConcurrencyTest {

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
    @Autowired private MedicalClaimRepository claimRepository;
    @Autowired private MedicalClaimBillLineRepository billLineRepository;
    @Autowired private MedicalClaimBillLineDocumentRepository billLineDocumentRepository;
    @Autowired private MedicalClaimDocumentRepository claimDocumentRepository;
    @Autowired private MedicalInvoiceIdentityRepository invoiceIdentityRepository;
    @Autowired private MedicalClaimAdmissibilityLineRepository admissibilityLineRepository;
    @Autowired private MedicalClaimSubmissionLineRepository submissionLineRepository;
    @Autowired private MedicalClaimSubmissionRepository submissionRepository;
    @Autowired private MedicalClaimAuthorityDecisionRepository authorityDecisionRepository;
    @Autowired private MedicalClaimFinanceSanctionRepository financeSanctionRepository;
    @Autowired private MedicalClaimActionRepository actionRepository;

    private Department department;
    private Department financeDept;
    private Designation designation;
    private Employee employee;
    private Employee hrChecker;
    private Employee finChecker;
    private Employee directorFinance;
    private Employee managingDirector;
    private PostMaster dfPost;
    private PostMaster mdPost;
    private Long claimId;

    /**
     * This test is deliberately NOT @Transactional (see class javadoc), so its fixtures are real,
     * committed rows that must never collide with another test class's own hardcoded literals if
     * this test's best-effort tearDown() ever leaves something behind. A per-run suffix on every
     * unique-constrained field (department code/name, designation title, employee code/CPF
     * number/email, post code) makes that impossible regardless of cleanup success; PAN still
     * follows the DB's strict ^[A-Z]{5}[0-9]{4}[A-Z]$ format (see {@link #pan}).
     */
    private final String runSuffix = Long.toString(System.nanoTime(), 36).toUpperCase().replaceAll("[^A-Z0-9]", "X");
    /** medical_claim_actions.actor_employee_code is VARCHAR(20) - employee_code must stay short even with the suffix. */
    private final String shortSuffix = runSuffix.length() > 6 ? runSuffix.substring(runSuffix.length() - 6) : runSuffix;

    /** A unique, format-compliant PAN (exactly 5 letters + 4 digits + 1 letter) for fixture index {@code i} within this run. */
    private String pan(int i) {
        long n = System.nanoTime() + i * 7919L;
        char c1 = (char) ('A' + (int) (Math.abs(n / 10_000) % 26));
        char c2 = (char) ('A' + (int) (Math.abs(n / 260_000) % 26));
        char c3 = (char) ('A' + (int) (Math.abs(n / 6_760_000) % 26));
        char suffix = (char) ('A' + (int) (Math.abs(n / 175_760_000) % 26));
        int digits = (int) (Math.abs(n) % 10_000);
        return "MC" + c1 + c2 + c3 + String.format("%04d", digits) + suffix;
    }

    @BeforeEach
    void setUp() {
        // Department codes stay fixed (not suffixed): hrms.medical.finance-department-code below is
        // a compile-time @SpringBootTest property and must match this exact literal.
        department = departmentRepository.save(new Department("MCPC", "Medical Claim Payment Concurrency Test Dept " + runSuffix));
        financeDept = departmentRepository.save(new Department("FIN-MCPC", "Finance Test Dept " + runSuffix));
        designation = designationRepository.save(new Designation("Medical Claim Payment Concurrency Test Officer " + runSuffix));

        employee = employeeRepository.save(new Employee("M1-" + shortSuffix, Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan(1), "CPFMCPC1" + runSuffix, "mcpc1" + runSuffix + "@example.com",
                "9000000001", LocalDate.now().minusYears(5), department, designation));
        hrChecker = employeeRepository.save(new Employee("M2-" + shortSuffix, Salutation.MR, "HrChecker", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan(2), "CPFMCPC2" + runSuffix, "mcpc2" + runSuffix + "@example.com",
                "9000000002", LocalDate.now().minusYears(5), department, designation));
        finChecker = employeeRepository.save(new Employee("M3-" + shortSuffix, Salutation.MR, "FinChecker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan(3), "CPFMCPC3" + runSuffix, "mcpc3" + runSuffix + "@example.com",
                "9000000003", LocalDate.now().minusYears(5), department, designation));
        directorFinance = employeeRepository.save(new Employee("M4-" + shortSuffix, Salutation.MR, "Director", "Finance", Gender.MALE,
                LocalDate.of(1980, 1, 1), MaritalStatus.SINGLE, pan(4), "CPFMCPC4" + runSuffix, "mcpc4" + runSuffix + "@example.com",
                "9000000004", LocalDate.now().minusYears(10), financeDept, designation));
        managingDirector = employeeRepository.save(new Employee("M5-" + shortSuffix, Salutation.MR, "Managing", "Director", Gender.MALE,
                LocalDate.of(1975, 1, 1), MaritalStatus.SINGLE, pan(5), "CPFMCPC5" + runSuffix, "mcpc5" + runSuffix + "@example.com",
                "9000000005", LocalDate.now().minusYears(15), department, designation));

        dfPost = postMasterRepository.save(new PostMaster("DF-POST-MCPC" + runSuffix, "Director Finance", financeDept, designation, true));
        mdPost = postMasterRepository.save(new PostMaster("MD-POST-MCPC" + runSuffix, "Managing Director", department, designation, true));
        authorityConfigurationRepository.save(new PostAuthorityConfiguration(dfPost, PostAuthorityType.DIRECTOR,
                financeDept, null, null, null, LocalDate.of(2020, 1, 1), "MCPC test fixture", null, null, "SYSTEM_ADMIN"));
        authorityConfigurationRepository.save(new PostAuthorityConfiguration(mdPost, PostAuthorityType.HEAD_OF_ORGANISATION,
                null, null, null, null, LocalDate.of(2020, 1, 1), "MCPC test fixture", null, null, "SYSTEM_ADMIN"));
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
        gateService.directorFinanceDecision(claimId, directorFinance.getId(), true, "Concurred");
        gateService.managingDirectorDecision(claimId, managingDirector.getId(), true, "Approved");
    }

    @AfterEach
    void tearDown() {
        attempt(() -> authorityDecisionRepository.findBySanction_Claim_Id(claimId).forEach(authorityDecisionRepository::delete));
        attempt(() -> financeSanctionRepository.findByClaim_IdOrderByIdDesc(claimId).forEach(financeSanctionRepository::delete));
        attempt(() -> actionRepository.findByClaim_IdOrderByActedAtAsc(claimId).forEach(actionRepository::delete));
        attempt(() -> admissibilityLineRepository.findBySubmissionLine_Submission_IdOrderByIdAsc(
                submissionRepository.findTopByClaim_IdOrderByVersionDesc(claimId).map(s -> s.getId()).orElse(-1L)).forEach(admissibilityLineRepository::delete));
        attempt(() -> submissionLineRepository.findBySubmission_IdOrderByIdAsc(
                submissionRepository.findTopByClaim_IdOrderByVersionDesc(claimId).map(s -> s.getId()).orElse(-1L)).forEach(submissionLineRepository::delete));
        attempt(() -> submissionRepository.findByClaim_IdOrderByVersionDesc(claimId).forEach(submissionRepository::delete));
        attempt(() -> billLineRepository.findByClaim_IdOrderByIdAsc(claimId).forEach(line -> {
            billLineDocumentRepository.findByBillLine_IdOrderByIdAsc(line.getId()).forEach(billLineDocumentRepository::delete);
            billLineRepository.delete(line);
        }));
        attempt(() -> claimDocumentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId).forEach(doc -> {
            invoiceIdentityRepository.findByClaimDocument_Id(doc.getId()).ifPresent(invoiceIdentityRepository::delete);
            claimDocumentRepository.delete(doc);
        }));
        attempt(() -> claimRepository.deleteById(claimId));
        attempt(() -> incumbencyRepository.findByPostIdAsOf(dfPost.getId(), LocalDate.now()).forEach(incumbencyRepository::delete));
        attempt(() -> incumbencyRepository.findByPostIdAsOf(mdPost.getId(), LocalDate.now()).forEach(incumbencyRepository::delete));
        attempt(() -> authorityConfigurationRepository.deleteAll(authorityConfigurationRepository.findByPost_IdOrderByEffectiveFromDesc(dfPost.getId())));
        attempt(() -> authorityConfigurationRepository.deleteAll(authorityConfigurationRepository.findByPost_IdOrderByEffectiveFromDesc(mdPost.getId())));
        attempt(() -> postMasterRepository.delete(dfPost));
        attempt(() -> postMasterRepository.delete(mdPost));
        attempt(() -> employeeRepository.delete(employee));
        attempt(() -> employeeRepository.delete(hrChecker));
        attempt(() -> employeeRepository.delete(finChecker));
        attempt(() -> employeeRepository.delete(directorFinance));
        attempt(() -> employeeRepository.delete(managingDirector));
        attempt(() -> departmentRepository.delete(department));
        attempt(() -> departmentRepository.delete(financeDept));
        attempt(() -> designationRepository.delete(designation));
    }

    private void attempt(Runnable step) {
        try {
            step.run();
        } catch (Exception ignored) {
            // best-effort cleanup, mirrors CpfLoanConcurrencyTest
        }
    }

    @Test
    void concurrentChannelDecisionsOnTheSameClaimNeverProduceAnInconsistentState() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Object> salaryBatchAttempt = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return claimsBillWorkspaceService.decideMedicalClaimChannel(claimId, PaymentChannel.SALARY_BATCH, finChecker.getId());
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            CompletableFuture<Object> supplementaryBillAttempt = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return claimsBillWorkspaceService.decideMedicalClaimChannel(claimId, PaymentChannel.SUPPLEMENTARY_BILL, finChecker.getId());
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            Object salaryResult = salaryBatchAttempt.get(20, TimeUnit.SECONDS);
            Object supplementaryResult = supplementaryBillAttempt.get(20, TimeUnit.SECONDS);

            int successCount = 0;
            if (salaryResult instanceof MedicalClaim) successCount++;
            if (supplementaryResult instanceof MedicalClaim) successCount++;
            // Exactly one of the two concurrent callers wins the race - never both, never neither.
            assertThat(successCount).isEqualTo(1);

            if (salaryResult instanceof Exception e) assertThat(e).isInstanceOf(BusinessRuleViolationException.class);
            if (supplementaryResult instanceof Exception e) assertThat(e).isInstanceOf(BusinessRuleViolationException.class);

            MedicalClaim finalClaim = claimRepository.findById(claimId).orElseThrow();
            assertThat(finalClaim.getPaymentChannel()).isNotNull();
            // Internal consistency: SUPPLEMENTARY_BILL implies pickedUpForPayment=true; SALARY_BATCH implies
            // it stays false (the payroll sweep, not this call, flips it) - never the mismatched combination
            // the pre-fix race could produce (e.g. channel=SALARY_BATCH but pickedUpForPayment=true already).
            if (finalClaim.getPaymentChannel() == PaymentChannel.SUPPLEMENTARY_BILL) {
                assertThat(finalClaim.isPickedUpForPayment()).isTrue();
            } else {
                assertThat(finalClaim.isPickedUpForPayment()).isFalse();
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
