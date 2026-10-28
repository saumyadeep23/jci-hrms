package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A REAL, genuinely concurrent (two OS threads, two separate transactions/connections) race on
 * {@code MedicalClaimDraftGenerationService.generate()} for the SAME claim - proves the partial
 * unique index + claim row lock make "at most one in-flight generation per claim" true under real
 * concurrency, not just in a single-threaded unit test. Deliberately NOT @Transactional (see
 * MedicalClaimPaymentConcurrencyTest's own javadoc for why a shared test transaction cannot be
 * used here).
 */
@SpringBootTest
class MedicalClaimDraftGenerationConcurrencyTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimDocumentService documentService;
    @Autowired private MedicalClaimDraftGenerationService generationService;
    @Autowired private TestMedicalDocumentExtractionProvider testProvider;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private MedicalClaimRepository claimRepository;
    @Autowired private MedicalClaimDocumentRepository documentRepository;
    @Autowired private JdbcTemplate jdbc;

    private final String runSuffix = UUID.randomUUID().toString().substring(0, 8);
    private Employee employee;
    private Long claimId;

    @BeforeEach
    void setUp() {
        testProvider.clear();
        Department department = departmentRepository.save(new Department("MDGC-" + runSuffix, "Draft Gen Concurrency Test " + runSuffix));
        Designation designation = designationRepository.save(new Designation("Draft Gen Concurrency Officer " + runSuffix));
        employee = employeeRepository.save(new Employee("MDGC-" + runSuffix, Salutation.MR, "Concurrent", "Employee", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMDGC" + runSuffix, "mdgc" + runSuffix + "@example.com",
                "9000000001", LocalDate.of(2020, 1, 1), department, designation));
        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
        documentService.upload(claimId, employee.getEmployeeCode(), "PHARMACY_INVOICE", 1, 1,
                new MockMultipartFile("file", "doc.pdf", "application/pdf", "%PDF-1.4 concurrency test".getBytes()));
    }

    @AfterEach
    void tearDown() {
        testProvider.setArtificialDelayMs(0);
        // FK order: decisions -> lines -> document results -> generations -> actions -> documents -> claim -> employee.
        attempt(() -> jdbc.update("DELETE FROM medical_claim_draft_generation_line_decisions WHERE generation_line_id IN "
                + "(SELECT l.id FROM medical_claim_draft_generation_lines l JOIN medical_claim_draft_generations g ON l.generation_id=g.id WHERE g.claim_id=?)", claimId));
        attempt(() -> jdbc.update("DELETE FROM medical_claim_draft_generation_lines WHERE generation_id IN "
                + "(SELECT id FROM medical_claim_draft_generations WHERE claim_id=?)", claimId));
        attempt(() -> jdbc.update("DELETE FROM medical_claim_draft_generation_document_results WHERE generation_id IN "
                + "(SELECT id FROM medical_claim_draft_generations WHERE claim_id=?)", claimId));
        attempt(() -> jdbc.update("DELETE FROM medical_claim_draft_generations WHERE claim_id=?", claimId));
        attempt(() -> jdbc.update("DELETE FROM medical_claim_actions WHERE claim_id=?", claimId));
        attempt(() -> documentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId).forEach(documentRepository::delete));
        attempt(() -> claimRepository.deleteById(claimId));
        attempt(() -> employeeRepository.delete(employee));
    }

    private void attempt(Runnable step) {
        try {
            step.run();
        } catch (Exception ignored) {
            // best-effort cleanup, mirrors MedicalClaimPaymentConcurrencyTest
        }
    }

    @Test
    void onlyOneOfTwoConcurrentGenerateCallsProceedsWhileTheOtherIsPending() throws Exception {
        // Widens phase 2's window so the second thread's phase 1 deterministically observes the
        // first run's still-PENDING status, rather than racing to see two already-terminal runs.
        testProvider.setArtificialDelayMs(2000);

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return generationService.generate(claimId, employee.getEmployeeCode());
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            CompletableFuture<Object> second = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    Thread.sleep(300); // lets the first caller's phase 1 commit (fast) before this one starts phase 1.
                    return generationService.generate(claimId, employee.getEmployeeCode());
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            Object firstResult = first.get(15, TimeUnit.SECONDS);
            Object secondResult = second.get(15, TimeUnit.SECONDS);

            List<Object> results = List.of(firstResult, secondResult);
            long rejectedCount = results.stream().filter(r -> r instanceof BusinessRuleViolationException e
                    && e.getMessage().contains("already in progress")).count();
            long succeededCount = results.stream().filter(r -> r instanceof in.gov.jci.hrms.dto.MedicalClaimDraftGenerationResponse).count();

            assertThat(rejectedCount).isEqualTo(1);
            assertThat(succeededCount).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }
}
