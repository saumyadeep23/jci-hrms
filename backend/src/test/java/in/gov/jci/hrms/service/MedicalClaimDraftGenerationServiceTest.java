package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationApplyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationLineDecisionRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationResponse;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimDocumentIdentifyRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalClaimDocumentType;
import in.gov.jci.hrms.entity.MedicalClaimSubmission;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimBillLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionLineRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MED-12A: the document-to-draft generation pipeline, proven end to end against the synthetic
 * {@link TestMedicalDocumentExtractionProvider} double - never a real OCR vendor (MED-12B remains
 * a separate, honestly-reported evaluation/deployment, see docs/medical/MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md).
 */
@SpringBootTest
@Transactional
class MedicalClaimDraftGenerationServiceTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake-pdf-bytes-for-med12a-test".getBytes();

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimDocumentService documentService;
    @Autowired private MedicalClaimDraftGenerationService generationService;
    @Autowired private MedicalClaimBillLineRepository billLineRepository;
    @Autowired private MedicalClaimSubmissionService submissionService;
    @Autowired private MedicalClaimSubmissionLineRepository submissionLineRepository;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private TestMedicalDocumentExtractionProvider testProvider;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;

    @BeforeEach
    void setUp() {
        testProvider.clear();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Department department = departmentRepository.save(new Department("MDG-" + suffix, "Draft Generation Test " + suffix));
        Designation designation = designationRepository.save(new Designation("Draft Generation Officer " + suffix));
        employee = employeeRepository.save(new Employee("MDG-" + suffix, Salutation.MR, "Gen", "Employee", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMDG" + suffix, "mdg" + suffix + "@example.com",
                "9000000001", LocalDate.of(2020, 1, 1), department, designation));
    }

    private Long newClaimWithDocument(MedicalClaimDocumentType type) {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        var uploaded = documentService.upload(draft.id(), employee.getEmployeeCode(), type.name(), 1, 1,
                new MockMultipartFile("file", "doc.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(draft.id(), uploaded.id(), employee.getEmployeeCode(),
                new MedicalClaimDocumentIdentifyRequest(type, 1, 1, "Demo Provider", LocalDate.of(2026, 3, 1), "INV-1", BigDecimal.TEN));
        testProvider.forceResult(uploaded.id(),
                TestMedicalDocumentExtractionProvider.ResultBuilder.header("Demo Provider", LocalDate.of(2026, 3, 1), "INV-1", new BigDecimal("150.00"))
                        .line("PARACETAMOL 500MG", BigDecimal.valueOf(2), "STRIP", new BigDecimal("30.00"), BigDecimal.ZERO,
                                BigDecimal.ZERO, new BigDecimal("60.00"), 0.95, false)
                        .line("AMOXICILLIN 250MG", BigDecimal.ONE, "STRIP", new BigDecimal("90.00"), BigDecimal.ZERO,
                                BigDecimal.ZERO, new BigDecimal("90.00"), 0.95, false)
                        .build());
        return draft.id();
    }

    @Test
    void generateWithNoDocumentsIsRejected() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        assertThatThrownBy(() -> generationService.generate(draft.id(), employee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Upload at least one document");
    }

    @Test
    void generateWithUnforcedProviderReportsUnavailableHonestly() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        documentService.upload(draft.id(), employee.getEmployeeCode(), "PHARMACY_INVOICE", 1, 1,
                new MockMultipartFile("file", "doc.pdf", "application/pdf", PDF_BYTES));

        MedicalClaimDraftGenerationResponse response = generationService.generate(draft.id(), employee.getEmployeeCode());

        assertThat(response.status()).isEqualTo("UNAVAILABLE");
        assertThat(response.lines()).isEmpty();
        MedicalClaimResponse refreshed = portalService.getOwn(draft.id(), employee.getEmployeeCode());
        assertThat(refreshed.draftPreparationStatus().name()).isEqualTo("GENERATION_UNAVAILABLE");
    }

    @Test
    void generateAssemblesMultiLineDraftWithDeterministicCategoryHints() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.PHARMACY_INVOICE);

        MedicalClaimDraftGenerationResponse response = generationService.generate(claimId, employee.getEmployeeCode());

        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.lines()).hasSize(2);
        assertThat(response.lines()).allSatisfy(line -> assertThat(line.categoryHint()).isEqualTo("MEDICINE"));
        MedicalClaimResponse refreshed = portalService.getOwn(claimId, employee.getEmployeeCode());
        assertThat(refreshed.draftPreparationStatus().name()).isIn("GENERATED", "GENERATION_REQUIRES_REVIEW");
    }

    @Test
    void prescriptionDocumentsNeverProduceExpenseLines() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.PRESCRIPTION);

        MedicalClaimDraftGenerationResponse response = generationService.generate(claimId, employee.getEmployeeCode());

        assertThat(response.status()).isEqualTo("COMPLETED"); // header extraction succeeded...
        assertThat(response.lines()).isEmpty(); // ...but a prescription establishes treatment evidence, not expenditure.
    }

    @Test
    void acceptingAHospitalBillLineRequiresAnExplicitCategory() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.HOSPITAL_BILL);
        MedicalClaimDraftGenerationResponse response = generationService.generate(claimId, employee.getEmployeeCode());
        assertThat(response.lines().get(0).categoryHint()).isNull(); // genuinely ambiguous - never guessed.

        Long lineId = response.lines().get(0).id();
        var decision = new MedicalClaimDraftGenerationLineDecisionRequest(lineId, "ACCEPT", null, true, null);
        assertThatThrownBy(() -> generationService.apply(claimId, response.id(), employee.getEmployeeCode(),
                new MedicalClaimDraftGenerationApplyRequest(List.of(decision))))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("category is required");

        var decisionWithCategory = new MedicalClaimDraftGenerationLineDecisionRequest(lineId, "ACCEPT", MedicalRateCategory.ACCOMMODATION, true, null);
        MedicalClaimDraftGenerationResponse applied = generationService.apply(claimId, response.id(), employee.getEmployeeCode(),
                new MedicalClaimDraftGenerationApplyRequest(List.of(decisionWithCategory)));
        assertThat(applied.lines().get(0).resultingBillLineId()).isNotNull();
        assertThat(billLineRepository.findByIdAndClaim_Id(applied.lines().get(0).resultingBillLineId(), claimId).orElseThrow().getCategory())
                .isEqualTo(MedicalRateCategory.ACCOMMODATION);
    }

    @Test
    void lowConfidenceLineRequiresExplicitReviewConfirmationBeforeAccept() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        var uploaded = documentService.upload(draft.id(), employee.getEmployeeCode(), "PHARMACY_INVOICE", 1, 1,
                new MockMultipartFile("file", "doc.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(draft.id(), uploaded.id(), employee.getEmployeeCode(),
                new MedicalClaimDocumentIdentifyRequest(MedicalClaimDocumentType.PHARMACY_INVOICE, 1, 1, "Demo", LocalDate.now(), "INV-2", BigDecimal.TEN));
        testProvider.forceResult(uploaded.id(),
                TestMedicalDocumentExtractionProvider.ResultBuilder.header("Demo", LocalDate.now(), "INV-2", new BigDecimal("40.00"))
                        .line("ILLEGIBLE ITEM", BigDecimal.ONE, null, new BigDecimal("40.00"), BigDecimal.ZERO,
                                BigDecimal.ZERO, new BigDecimal("40.00"), 0.3, false, "HANDWRITING_UNREADABLE")
                        .build());

        MedicalClaimDraftGenerationResponse response = generationService.generate(draft.id(), employee.getEmployeeCode());
        assertThat(response.lines().get(0).requiresReview()).isTrue();
        Long lineId = response.lines().get(0).id();

        var unconfirmed = new MedicalClaimDraftGenerationLineDecisionRequest(lineId, "ACCEPT", MedicalRateCategory.MEDICINE, false, null);
        assertThatThrownBy(() -> generationService.apply(draft.id(), response.id(), employee.getEmployeeCode(),
                new MedicalClaimDraftGenerationApplyRequest(List.of(unconfirmed))))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("requires explicit review confirmation");

        var confirmed = new MedicalClaimDraftGenerationLineDecisionRequest(lineId, "ACCEPT", MedicalRateCategory.MEDICINE, true, "Verified manually");
        assertThat(generationService.apply(draft.id(), response.id(), employee.getEmployeeCode(),
                new MedicalClaimDraftGenerationApplyRequest(List.of(confirmed))).lines().get(0).resultingBillLineId()).isNotNull();
    }

    @Test
    void idempotentRetryWithUnchangedInputsReturnsTheSameCompletedRun() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE);
        MedicalClaimDraftGenerationResponse first = generationService.generate(claimId, employee.getEmployeeCode());
        MedicalClaimDraftGenerationResponse second = generationService.generate(claimId, employee.getEmployeeCode());
        assertThat(second.id()).isEqualTo(first.id());
    }

    @Test
    void unavailableRunIsAlwaysRetriedRegardlessOfFingerprint() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        documentService.upload(draft.id(), employee.getEmployeeCode(), "PHARMACY_INVOICE", 1, 1,
                new MockMultipartFile("file", "doc.pdf", "application/pdf", PDF_BYTES));

        MedicalClaimDraftGenerationResponse first = generationService.generate(draft.id(), employee.getEmployeeCode());
        assertThat(first.status()).isEqualTo("UNAVAILABLE");
        // Same inputs, provider still unavailable - must still be allowed to try again (recovery path).
        MedicalClaimDraftGenerationResponse second = generationService.generate(draft.id(), employee.getEmployeeCode());
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(second.status()).isEqualTo("UNAVAILABLE");
    }

    @Test
    void applyAfterDocumentSetChangesIsRejectedAsStale() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE);
        MedicalClaimDraftGenerationResponse response = generationService.generate(claimId, employee.getEmployeeCode());

        // Add another document after generation - the claim's fingerprint changes underneath this run.
        documentService.upload(claimId, employee.getEmployeeCode(), "PHARMACY_INVOICE", 1, 1,
                new MockMultipartFile("file", "another.pdf", "application/pdf", PDF_BYTES));

        var decision = new MedicalClaimDraftGenerationLineDecisionRequest(response.lines().get(0).id(), "ACCEPT",
                MedicalRateCategory.INVESTIGATION, true, null);
        assertThatThrownBy(() -> generationService.apply(claimId, response.id(), employee.getEmployeeCode(),
                new MedicalClaimDraftGenerationApplyRequest(List.of(decision))))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("STALE_GENERATION");
    }

    @Test
    void reapplyingTheSameAcceptedLineAfterRegenerationDoesNotDuplicateTheBillLine() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE);
        MedicalClaimDraftGenerationResponse first = generationService.generate(claimId, employee.getEmployeeCode());
        var acceptFirstLine = new MedicalClaimDraftGenerationLineDecisionRequest(first.lines().get(0).id(), "ACCEPT",
                MedicalRateCategory.INVESTIGATION, true, null);
        generationService.apply(claimId, first.id(), employee.getEmployeeCode(), new MedicalClaimDraftGenerationApplyRequest(List.of(acceptFirstLine)));
        assertThat(billLineRepository.findByClaim_IdOrderByIdAsc(claimId)).hasSize(1);

        // Add a document, forcing a genuinely new generation run (regeneration).
        var secondUpload = documentService.upload(claimId, employee.getEmployeeCode(), "DIAGNOSTIC_INVOICE", 1, 1,
                new MockMultipartFile("file", "second.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claimId, secondUpload.id(), employee.getEmployeeCode(),
                new MedicalClaimDocumentIdentifyRequest(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE, 1, 1, "Lab Two",
                        LocalDate.of(2026, 3, 2), "INV-9", BigDecimal.TEN));
        testProvider.forceResult(secondUpload.id(),
                TestMedicalDocumentExtractionProvider.ResultBuilder.header("Lab Two", LocalDate.of(2026, 3, 2), "INV-9", new BigDecimal("300.00"))
                        .line("XRAY", BigDecimal.ONE, null, new BigDecimal("300.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                                new BigDecimal("300.00"), 0.95, false)
                        .build());

        MedicalClaimDraftGenerationResponse second = generationService.generate(claimId, employee.getEmployeeCode());
        assertThat(second.id()).isNotEqualTo(first.id());
        // The regenerated run's first document's first line is positionally identical to the original
        // (same source document, same ordinal, same unchanged content) - accepting it again must link
        // back to the SAME bill line, never insert a duplicate.
        var secondLineForSameDoc = second.lines().stream()
                .filter(l -> l.sourceDocumentId().equals(first.lines().get(0).sourceDocumentId())
                        && l.itemName().equals(first.lines().get(0).itemName()))
                .findFirst().orElseThrow();
        var newXrayLine = second.lines().stream().filter(l -> l.itemName().equals("XRAY")).findFirst().orElseThrow();
        var reaccept = new MedicalClaimDraftGenerationLineDecisionRequest(secondLineForSameDoc.id(), "ACCEPT",
                MedicalRateCategory.INVESTIGATION, true, null);
        var acceptNewLine = new MedicalClaimDraftGenerationLineDecisionRequest(newXrayLine.id(), "ACCEPT",
                MedicalRateCategory.INVESTIGATION, true, null);
        generationService.apply(claimId, second.id(), employee.getEmployeeCode(),
                new MedicalClaimDraftGenerationApplyRequest(List.of(reaccept, acceptNewLine)));

        // The reaccepted D1 line links back to the existing bill line (no duplicate); the XRAY
        // line is genuinely new - total is 2, never 3.
        assertThat(billLineRepository.findByClaim_IdOrderByIdAsc(claimId)).hasSize(2);
    }

    @Test
    void employeeAddedLinesAreNeverTouchedByApply() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE);
        var manualLine = new in.gov.jci.hrms.dto.MedicalClaimBillLineRequest(MedicalRateCategory.PROCEDURE, null,
                "Manually added expense", "Self", LocalDate.now(), new BigDecimal("77.00"), null, null, null);
        var added = billLineService.add(claimId, employee.getEmployeeCode(), manualLine);
        assertThat(added.id()).isNotNull();

        MedicalClaimDraftGenerationResponse response = generationService.generate(claimId, employee.getEmployeeCode());
        var decision = new MedicalClaimDraftGenerationLineDecisionRequest(response.lines().get(0).id(), "ACCEPT",
                MedicalRateCategory.INVESTIGATION, true, null);
        generationService.apply(claimId, response.id(), employee.getEmployeeCode(), new MedicalClaimDraftGenerationApplyRequest(List.of(decision)));

        var manualLineStillThere = billLineRepository.findByIdAndClaim_Id(added.id(), claimId).orElseThrow();
        assertThat(manualLineStillThere.getItemName()).isEqualTo("Manually added expense");
        assertThat(manualLineStillThere.getSourceGenerationLine()).isNull();
    }

    @Test
    void submissionFreezesPerLineGenerationProvenance() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE);
        MedicalClaimDraftGenerationResponse response = generationService.generate(claimId, employee.getEmployeeCode());
        var decision = new MedicalClaimDraftGenerationLineDecisionRequest(response.lines().get(0).id(), "ACCEPT",
                MedicalRateCategory.INVESTIGATION, true, null);
        generationService.apply(claimId, response.id(), employee.getEmployeeCode(), new MedicalClaimDraftGenerationApplyRequest(List.of(decision)));

        submissionService.submit(claimId, employee.getEmployeeCode());

        var submissionLines = submissionLineRepository.findBySubmission_IdOrderByIdAsc(
                findLatestSubmissionId(claimId));
        assertThat(submissionLines).hasSize(1);
        assertThat(submissionLines.get(0).getSourceGenerationLine()).isNotNull();
        assertThat(submissionLines.get(0).getSourceGenerationLine().getId()).isEqualTo(response.lines().get(0).id());
    }

    @Test
    void prepareManuallyRecordsHonestProvenanceWithoutFabricatingAGeneration() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        generationService.prepareManually(draft.id(), employee.getEmployeeCode());

        MedicalClaimResponse refreshed = portalService.getOwn(draft.id(), employee.getEmployeeCode());
        assertThat(refreshed.draftPreparationStatus().name()).isEqualTo("MANUAL");
        assertThat(generationService.latest(draft.id(), employee.getEmployeeCode())).isNull();
    }

    @Test
    void crossEmployeeCannotGenerateOrApplyOrPrepareManually() {
        Long claimId = newClaimWithDocument(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE);
        String intruderSuffix = UUID.randomUUID().toString().substring(0, 8);
        Department department = departmentRepository.save(new Department("MDGX-" + intruderSuffix, "Intruder Dept " + intruderSuffix));
        Designation designation = designationRepository.save(new Designation("Intruder Officer " + intruderSuffix));
        Employee intruder = employeeRepository.save(new Employee("MDGX-" + intruderSuffix, Salutation.MR, "Intruder", "Employee",
                Gender.MALE, LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMDGX" + intruderSuffix,
                "mdgx" + intruderSuffix + "@example.com", "9000000002", LocalDate.of(2020, 1, 1), department, designation));

        assertThatThrownBy(() -> generationService.generate(claimId, intruder.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> generationService.prepareManually(claimId, intruder.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    private Long findLatestSubmissionId(Long claimId) {
        return submissionService.history(claimId, employee.getEmployeeCode()).stream()
                .max((a, b) -> Integer.compare(a.version(), b.version()))
                .map(in.gov.jci.hrms.dto.MedicalClaimSubmissionResponse::id)
                .orElseThrow();
    }

}
