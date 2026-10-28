package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationApplyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationLineDecisionRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDependent;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimAction;
import in.gov.jci.hrms.entity.MedicalClaimActionType;
import in.gov.jci.hrms.entity.MedicalClaimBillLine;
import in.gov.jci.hrms.entity.MedicalClaimDocument;
import in.gov.jci.hrms.entity.MedicalClaimDocumentType;
import in.gov.jci.hrms.entity.MedicalClaimDraftGeneration;
import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationDocumentResult;
import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationLine;
import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationLineDecision;
import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationLineDecisionType;
import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationStatus;
import in.gov.jci.hrms.entity.MedicalDraftPreparationStatus;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimActionRepository;
import in.gov.jci.hrms.repository.MedicalClaimBillLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimDraftGenerationDocumentResultRepository;
import in.gov.jci.hrms.repository.MedicalClaimDraftGenerationLineDecisionRepository;
import in.gov.jci.hrms.repository.MedicalClaimDraftGenerationLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimDraftGenerationRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * MED-12A: the document-to-draft generation pipeline. Orchestrates extraction via
 * {@link MedicalDocumentExtractionProvider} in three phases so that the (potentially slow, real)
 * extraction call is never made while holding the per-claim row lock:
 * <ol>
 *   <li><b>Phase 1</b> (locked, short transaction): validate, enforce bounds, compute the input
 *       fingerprint, decide idempotent-return / reject-concurrent / create-PENDING, commit.</li>
 *   <li><b>Phase 2</b> (no lock, wall-clock-bounded): call the provider per document.</li>
 *   <li><b>Phase 3</b> (re-lock, short transaction): re-validate the claim AND the generation row
 *       are still in the state phase 1 left them before writing anything - a discarded, submitted,
 *       changed, or already-abandoned-and-reaped run writes no generation lines.</li>
 * </ol>
 * This class is deliberately NOT {@code @Transactional} itself - see {@link PunchSubmissionService}
 * for the same "manual TransactionTemplate, no class-level annotation" shape.
 */
@Service
public class MedicalClaimDraftGenerationService {

    private static final Logger log = LoggerFactory.getLogger(MedicalClaimDraftGenerationService.class);

    /** Pipeline contract version - bump whenever the assembly/reconciliation logic changes meaningfully. */
    static final int SCHEMA_VERSION = 1;
    private static final double LOW_CONFIDENCE_THRESHOLD = 0.6;

    /** Only these document types ever produce expense-line candidates - a prescription/referral/
     * discharge-summary establishes treatment evidence, not expenditure; an estimate is not
     * evidence of actual payment. */
    private static final Set<MedicalClaimDocumentType> EXPENSE_EVIDENCE_TYPES = EnumSet.of(
            MedicalClaimDocumentType.CONSULTATION_RECEIPT, MedicalClaimDocumentType.PHARMACY_INVOICE,
            MedicalClaimDocumentType.DIAGNOSTIC_INVOICE, MedicalClaimDocumentType.HOSPITAL_BILL);

    /** Deterministic mapping only where unambiguous - HOSPITAL_BILL stays null (accommodation vs.
     * procedure vs. package is genuinely ambiguous) and requires the employee to pick explicitly. */
    private static final Map<MedicalClaimDocumentType, MedicalRateCategory> CATEGORY_HINTS = Map.of(
            MedicalClaimDocumentType.CONSULTATION_RECEIPT, MedicalRateCategory.CONSULTATION,
            MedicalClaimDocumentType.DIAGNOSTIC_INVOICE, MedicalRateCategory.INVESTIGATION,
            MedicalClaimDocumentType.PHARMACY_INVOICE, MedicalRateCategory.MEDICINE);

    private final MedicalClaimPortalService claimPortalService;
    private final MedicalClaimRepository claimRepository;
    private final MedicalClaimDocumentRepository documentRepository;
    private final EmployeeRepository employeeRepository;
    private final MedicalClaimDraftGenerationRepository generationRepository;
    private final MedicalClaimDraftGenerationDocumentResultRepository documentResultRepository;
    private final MedicalClaimDraftGenerationLineRepository lineRepository;
    private final MedicalClaimDraftGenerationLineDecisionRepository decisionRepository;
    private final MedicalClaimBillLineRepository billLineRepository;
    private final MedicalClaimActionRepository actionRepository;
    private final DocumentStorageService storageService;
    private final MedicalDocumentExtractionProvider extractionProvider;
    private final ObjectMapper objectMapper;

    private final TransactionTemplate txTemplate;
    private final ExecutorService extractionExecutor = Executors.newFixedThreadPool(2);

    private final long timeoutMs;
    private final long maxBytes;
    private final int maxDocumentsPerGeneration;
    private final int maxPagesPerGeneration;
    private final long maxTotalDurationMs;

    public MedicalClaimDraftGenerationService(
            MedicalClaimPortalService claimPortalService, MedicalClaimRepository claimRepository,
            MedicalClaimDocumentRepository documentRepository, EmployeeRepository employeeRepository,
            MedicalClaimDraftGenerationRepository generationRepository,
            MedicalClaimDraftGenerationDocumentResultRepository documentResultRepository,
            MedicalClaimDraftGenerationLineRepository lineRepository,
            MedicalClaimDraftGenerationLineDecisionRepository decisionRepository,
            MedicalClaimBillLineRepository billLineRepository, MedicalClaimActionRepository actionRepository,
            DocumentStorageService storageService, MedicalDocumentExtractionProvider extractionProvider,
            ObjectMapper objectMapper, PlatformTransactionManager transactionManager,
            @Value("${hrms.medical.extraction.timeout-ms:10000}") long timeoutMs,
            @Value("${hrms.medical.extraction.max-bytes:20971520}") long maxBytes,
            @Value("${hrms.medical.extraction.max-documents-per-generation:20}") int maxDocumentsPerGeneration,
            @Value("${hrms.medical.extraction.max-pages-per-generation:100}") int maxPagesPerGeneration,
            @Value("${hrms.medical.extraction.max-total-duration-ms:120000}") long maxTotalDurationMs) {
        this.claimPortalService = claimPortalService;
        this.claimRepository = claimRepository;
        this.documentRepository = documentRepository;
        this.employeeRepository = employeeRepository;
        this.generationRepository = generationRepository;
        this.documentResultRepository = documentResultRepository;
        this.lineRepository = lineRepository;
        this.decisionRepository = decisionRepository;
        this.billLineRepository = billLineRepository;
        this.actionRepository = actionRepository;
        this.storageService = storageService;
        this.extractionProvider = extractionProvider;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.timeoutMs = timeoutMs;
        this.maxBytes = maxBytes;
        this.maxDocumentsPerGeneration = maxDocumentsPerGeneration;
        this.maxPagesPerGeneration = maxPagesPerGeneration;
        this.maxTotalDurationMs = maxTotalDurationMs;
    }

    @PreDestroy
    void shutdownExtractionExecutor() {
        extractionExecutor.shutdownNow();
    }

    // =============================================================================================
    // generate() - the three-phase orchestration
    // =============================================================================================

    public MedicalClaimDraftGenerationResponse generate(Long claimId, String employeeCode) {
        PhaseOneOutcome outcome = txTemplate.execute(status -> doPhaseOne(claimId, employeeCode));
        if (outcome.shortCircuit != null) {
            return outcome.shortCircuit;
        }

        List<DocExtraction> extractions = doPhaseTwo(outcome.pendingRun);

        return txTemplate.execute(status -> doPhaseThree(outcome.pendingRun, extractions));
    }

    private record PhaseOneOutcome(MedicalClaimDraftGenerationResponse shortCircuit, PendingRun pendingRun) {
    }

    private record PendingRun(Long claimId, Long generationId, String employeeCode, String fingerprint,
                               Instant deadline, List<DocSnapshot> documents) {
    }

    private record DocSnapshot(Long documentId, MedicalClaimDocumentType documentType, byte[] bytes, String mimeType,
                                Integer pageStart, Integer pageEnd) {
    }

    private record DocExtraction(DocSnapshot snapshot, MedicalDocumentExtractionProvider.ExtractionResult result) {
    }

    private PhaseOneOutcome doPhaseOne(Long claimId, String employeeCode) {
        MedicalClaim claim = claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        List<MedicalClaimDocument> documents = documentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId);
        if (documents.isEmpty()) {
            throw new BusinessRuleViolationException("Upload at least one document before generating a draft");
        }
        if (documents.size() > maxDocumentsPerGeneration) {
            throw new BusinessRuleViolationException(
                    "This claim has " + documents.size() + " documents, exceeding the maximum of "
                            + maxDocumentsPerGeneration + " per generation attempt");
        }
        int totalPages = documents.stream().mapToInt(MedicalClaimDraftGenerationService::pageCount).sum();
        if (totalPages > maxPagesPerGeneration) {
            throw new BusinessRuleViolationException(
                    "This claim's documents total " + totalPages + " pages, exceeding the maximum of "
                            + maxPagesPerGeneration + " per generation attempt");
        }

        List<DocSnapshot> snapshots = new ArrayList<>();
        for (MedicalClaimDocument doc : documents) {
            byte[] bytes = readBytes(doc);
            snapshots.add(new DocSnapshot(doc.getId(), doc.getDocumentType(), bytes,
                    doc.getEmployeeDocument().getMimeType(), doc.getPageStart(), doc.getPageEnd()));
        }
        String fingerprint = computeFingerprint(claim, documents, snapshots);

        Optional<MedicalClaimDraftGeneration> latestOpt = generationRepository.findTopByClaim_IdOrderByIdDesc(claimId);
        if (latestOpt.isPresent()) {
            MedicalClaimDraftGeneration latest = latestOpt.get();
            if (latest.getStatus() == MedicalClaimDraftGenerationStatus.PENDING) {
                throw new BusinessRuleViolationException("A generation is already in progress for this claim");
            }
            // Status-dependent idempotency: a COMPLETED run with unchanged inputs is returned as-is
            // (no duplicate work); an UNAVAILABLE/FAILED run is ALWAYS retried regardless of
            // fingerprint - nothing useful was produced, so there is nothing to duplicate, and a
            // stale cached failure must never block recovery once the provider is healthy again.
            if (latest.getStatus() == MedicalClaimDraftGenerationStatus.COMPLETED
                    && latest.getInputFingerprint().equals(fingerprint)) {
                return new PhaseOneOutcome(toResponse(latest), null);
            }
        }

        Employee requestedBy = requireEmployee(employeeCode);
        Instant now = Instant.now();
        Instant deadline = now.plus(maxTotalDurationMs, ChronoUnit.MILLIS);
        MedicalClaimDraftGeneration generation = new MedicalClaimDraftGeneration(claim, UUID.randomUUID(),
                requestedBy, now, deadline, extractionProvider.providerCode(), extractionProvider.providerVersion(),
                SCHEMA_VERSION, fingerprint, buildManifest(claim, documents), documents.size());
        generation = generationRepository.saveAndFlush(generation);

        claim.setDraftPreparationStatus(MedicalDraftPreparationStatus.GENERATION_PENDING);
        claimRepository.save(claim);
        actionRepository.save(new MedicalClaimAction(claim, MedicalClaimActionType.DRAFT_GENERATION_REQUESTED,
                requestedBy, claim.getStatus(), claim.getStatus(), null,
                writeJson(Map.of("generationId", generation.getId(), "documentCount", documents.size()))));

        return new PhaseOneOutcome(null, new PendingRun(claimId, generation.getId(), employeeCode, fingerprint,
                deadline, snapshots));
    }

    private List<DocExtraction> doPhaseTwo(PendingRun run) {
        List<DocExtraction> results = new ArrayList<>();
        for (DocSnapshot doc : run.documents) {
            if (Instant.now().isAfter(run.deadline)) {
                log.warn("Medical draft generation {} exceeded its total duration bound; stopping with {} of {} documents processed",
                        run.generationId, results.size(), run.documents.size());
                break;
            }
            results.add(new DocExtraction(doc, extractOneBounded(run, doc)));
        }
        return results;
    }

    private MedicalDocumentExtractionProvider.ExtractionResult extractOneBounded(PendingRun run, DocSnapshot doc) {
        if (doc.bytes.length > maxBytes) {
            return MedicalDocumentExtractionProvider.ExtractionResult.unavailable("FILE_TOO_LARGE_FOR_EXTRACTION");
        }
        Callable<MedicalDocumentExtractionProvider.ExtractionResult> task = () -> extractionProvider.extract(
                new MedicalDocumentExtractionProvider.ExtractionRequest(run.claimId, doc.documentId,
                        doc.documentType.name(), doc.bytes, doc.mimeType, doc.pageStart, doc.pageEnd));
        Future<MedicalDocumentExtractionProvider.ExtractionResult> future = extractionExecutor.submit(task);
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("Medical document extraction timed out for document {} (generation {})", doc.documentId, run.generationId);
            return MedicalDocumentExtractionProvider.ExtractionResult.unavailable("EXTRACTION_TIMEOUT");
        } catch (Exception e) {
            log.warn("Medical document extraction failed for document {} (generation {}): {}",
                    doc.documentId, run.generationId, e.getClass().getSimpleName());
            return MedicalDocumentExtractionProvider.ExtractionResult.unavailable("EXTRACTION_ERROR");
        }
    }

    private MedicalClaimDraftGenerationResponse doPhaseThree(PendingRun run, List<DocExtraction> extractions) {
        Optional<MedicalClaim> claimOpt = claimRepository.findByIdForUpdate(run.claimId);
        Optional<MedicalClaimDraftGeneration> generationOpt = generationRepository.findByIdForUpdate(run.generationId);

        if (generationOpt.isEmpty() || generationOpt.get().getStatus() != MedicalClaimDraftGenerationStatus.PENDING) {
            // Already reaped by the abandoned-run sweep, or otherwise no longer pending - discard
            // these results silently rather than writing evidence for a run nothing is waiting on.
            log.info("Medical draft generation {} is no longer PENDING in phase 3 - discarding late results", run.generationId);
            return generationOpt.map(this::toResponse).orElseGet(() -> null);
        }
        MedicalClaimDraftGeneration generation = generationOpt.get();

        boolean claimChanged = claimOpt.isEmpty() || claimOpt.get().getStatus() != ReimbursementClaimStatus.DRAFT;
        String currentFingerprint = null;
        MedicalClaim claim = claimOpt.orElse(null);
        if (!claimChanged) {
            List<MedicalClaimDocument> currentDocs = documentRepository.findByClaim_IdOrderByUploadedAtAsc(run.claimId);
            currentFingerprint = computeFingerprintFromCurrent(claim, currentDocs);
            claimChanged = !run.fingerprint.equals(currentFingerprint);
        }

        if (claimChanged) {
            generation.fail(Instant.now(), "CLAIM_CHANGED_DURING_PROCESSING");
            if (claim != null) {
                if (claim.getDraftPreparationStatus() == MedicalDraftPreparationStatus.GENERATION_PENDING) {
                    claim.setDraftPreparationStatus(MedicalDraftPreparationStatus.DOCUMENT_INTAKE);
                }
                claimRepository.save(claim);
                actionRepository.save(new MedicalClaimAction(claim, MedicalClaimActionType.DRAFT_GENERATION_FAILED_STALE,
                        generation.getRequestedBy(), claim.getStatus(), claim.getStatus(), null,
                        writeJson(Map.of("generationId", generation.getId()))));
            }
            return toResponse(generation);
        }

        // --- assemble document results + candidate lines ---
        List<MedicalClaimDraftGenerationLine> allLines = new ArrayList<>();
        Set<String> runWarnings = new LinkedHashSet<>();

        // Cross-document duplicate detection: index (normalized provider, invoice number) -> net amounts seen.
        Map<String, List<BigDecimal>> seenByProviderInvoice = new HashMap<>();
        for (DocExtraction ex : extractions) {
            if (!ex.result.available() || ex.result.lines() == null) {
                continue;
            }
            String key = normalize(ex.result.providerName()) + "|" + normalize(ex.result.invoiceNumber());
            List<BigDecimal> amounts = ex.result.lines().stream().map(MedicalDocumentExtractionProvider.ExtractedLine::netAmount)
                    .filter(a -> a != null).collect(Collectors.toList());
            seenByProviderInvoice.merge(key, amounts, (a, b) -> { a.addAll(b); return a; });
        }

        boolean anyAvailable = false;
        for (DocExtraction ex : extractions) {
            MedicalClaimDocument document = documentRepository.findByIdAndClaim_Id(ex.snapshot.documentId, run.claimId).orElse(null);
            if (ex.result.available()) {
                anyAvailable = true;
            }

            List<String> headerWarnings = new ArrayList<>(
                    ex.result.documentWarningCodes() != null ? ex.result.documentWarningCodes() : List.of());
            if (!ex.result.available() && ex.result.reasonCode() != null) {
                headerWarnings.add(ex.result.reasonCode());
            }
            BigDecimal lineSum = ex.result.lines() != null
                    ? ex.result.lines().stream().map(MedicalDocumentExtractionProvider.ExtractedLine::netAmount)
                            .filter(a -> a != null).reduce(BigDecimal.ZERO, BigDecimal::add)
                    : BigDecimal.ZERO;
            if (ex.result.amount() != null && ex.result.lines() != null && !ex.result.lines().isEmpty()
                    && ex.result.amount().subtract(lineSum).abs().compareTo(new BigDecimal("0.01")) > 0) {
                headerWarnings.add("ARITHMETIC_DISCREPANCY");
            }
            String beneficiaryName = beneficiaryName(claim);
            if (ex.result.patientNameOnDocument() != null && beneficiaryName != null
                    && !namesLooselyMatch(ex.result.patientNameOnDocument(), beneficiaryName)) {
                headerWarnings.add("PATIENT_NAME_MISMATCH");
            }
            runWarnings.addAll(headerWarnings);

            Map<String, Object> fieldConfidence = new LinkedHashMap<>();
            if (ex.result.overallConfidence() != null) {
                fieldConfidence.put("overall", ex.result.overallConfidence());
            }
            MedicalClaimDraftGenerationDocumentResult docResult = new MedicalClaimDraftGenerationDocumentResult(
                    generation, document, ex.result.providerCode(), ex.result.providerVersion(), SCHEMA_VERSION,
                    ex.result.providerName(), ex.result.documentDate(), ex.result.invoiceNumber(), ex.result.amount(),
                    ex.result.patientNameOnDocument(), ex.result.treatmentInfo(),
                    headerWarnings.isEmpty() ? null : String.join(",", headerWarnings), writeJson(fieldConfidence));
            docResult = documentResultRepository.save(docResult);

            if (!EXPENSE_EVIDENCE_TYPES.contains(ex.snapshot.documentType) || ex.result.lines() == null) {
                continue;
            }
            int ordinal = 0;
            for (MedicalDocumentExtractionProvider.ExtractedLine extracted : ex.result.lines()) {
                if (extracted.netAmount() == null || extracted.itemName() == null || extracted.itemName().isBlank()) {
                    continue; // never fabricate a missing required value - skip rather than guess.
                }
                List<String> lineWarnings = new ArrayList<>(extracted.warningCodes() != null ? extracted.warningCodes() : List.of());
                lineWarnings.addAll(headerWarnings);
                String providerInvoiceKey = normalize(ex.result.providerName()) + "|" + normalize(ex.result.invoiceNumber());
                long sameAmountElsewhere = seenByProviderInvoice.entrySet().stream()
                        .filter(e -> !e.getKey().equals(providerInvoiceKey))
                        .flatMap(e -> e.getValue().stream())
                        .filter(a -> a.compareTo(extracted.netAmount()) == 0)
                        .count();
                if (sameAmountElsewhere > 0) {
                    lineWarnings.add("POSSIBLE_DUPLICATE_ACROSS_DOCUMENTS");
                }
                double confidence = extracted.confidence() != null ? extracted.confidence() : 0.0;
                boolean requiresReview = confidence < LOW_CONFIDENCE_THRESHOLD || !lineWarnings.isEmpty() || extracted.possibleDeposit();

                MedicalClaimDraftGenerationLine line = new MedicalClaimDraftGenerationLine(generation, docResult,
                        document, ex.snapshot.documentType, ex.snapshot.pageStart, ex.snapshot.pageEnd, ordinal,
                        expenseIdentityKey(ex.snapshot.documentId, ordinal), CATEGORY_HINTS.get(ex.snapshot.documentType),
                        extracted.itemName(), extracted.quantity(), extracted.unit(), extracted.unitAmount(),
                        extracted.discountAmount(), extracted.taxAmount(), extracted.netAmount(),
                        extracted.confidence() != null ? BigDecimal.valueOf(extracted.confidence()) : null,
                        lineWarnings.isEmpty() ? null : String.join(",", lineWarnings), extracted.possibleDeposit(),
                        requiresReview);
                allLines.add(lineRepository.save(line));
                runWarnings.addAll(lineWarnings);
                ordinal++;
            }
        }

        MedicalClaimDraftGenerationStatus terminalStatus = anyAvailable
                ? MedicalClaimDraftGenerationStatus.COMPLETED : MedicalClaimDraftGenerationStatus.UNAVAILABLE;
        generation.complete(terminalStatus, Instant.now(), runWarnings.isEmpty() ? null : String.join(",", runWarnings));

        MedicalDraftPreparationStatus newClaimStatus;
        if (terminalStatus == MedicalClaimDraftGenerationStatus.UNAVAILABLE) {
            newClaimStatus = MedicalDraftPreparationStatus.GENERATION_UNAVAILABLE;
        } else if (!runWarnings.isEmpty() || allLines.isEmpty() || allLines.stream().anyMatch(MedicalClaimDraftGenerationLine::isRequiresReview)) {
            newClaimStatus = MedicalDraftPreparationStatus.GENERATION_REQUIRES_REVIEW;
        } else {
            newClaimStatus = MedicalDraftPreparationStatus.GENERATED;
        }
        claim.setDraftPreparationStatus(newClaimStatus);
        claimRepository.save(claim);
        actionRepository.save(new MedicalClaimAction(claim,
                terminalStatus == MedicalClaimDraftGenerationStatus.UNAVAILABLE
                        ? MedicalClaimActionType.DRAFT_GENERATION_UNAVAILABLE : MedicalClaimActionType.DRAFT_GENERATION_COMPLETED,
                generation.getRequestedBy(), claim.getStatus(), claim.getStatus(), null,
                writeJson(Map.of("generationId", generation.getId(), "lineCount", allLines.size()))));

        return toResponse(generation);
    }

    // =============================================================================================
    // apply() - materialize reviewed decisions into live, editable bill lines (additive-only)
    // =============================================================================================

    @Transactional
    public MedicalClaimDraftGenerationResponse apply(Long claimId, Long generationId, String employeeCode,
                                                       MedicalClaimDraftGenerationApplyRequest request) {
        MedicalClaim claim = claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        MedicalClaimDraftGeneration generation = generationRepository.findById(generationId)
                .filter(g -> g.getClaim().getId().equals(claimId))
                .orElseThrow(() -> new BusinessRuleViolationException("Generation " + generationId + " not found on claim " + claimId));
        if (generation.getStatus() != MedicalClaimDraftGenerationStatus.COMPLETED) {
            throw new BusinessRuleViolationException("Only a completed generation run can be applied");
        }

        List<MedicalClaimDocument> currentDocs = documentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId);
        String currentFingerprint = computeFingerprintFromCurrent(claim, currentDocs);
        if (!currentFingerprint.equals(generation.getInputFingerprint())) {
            throw new BusinessRuleViolationException(
                    "STALE_GENERATION: this claim's documents or beneficiary changed since this draft was generated - "
                            + "generate again before applying");
        }

        Employee actor = requireEmployee(employeeCode);
        int accepted = 0;
        int excluded = 0;
        int reconciled = 0;
        if (request != null && request.decisions() != null) {
            for (MedicalClaimDraftGenerationLineDecisionRequest req : request.decisions()) {
                String outcome = applyOneDecision(claim, generationId, actor, req);
                switch (outcome) {
                    case "ACCEPT" -> accepted++;
                    case "EXCLUDE" -> excluded++;
                    default -> reconciled++;
                }
            }
        }

        actionRepository.save(new MedicalClaimAction(claim, MedicalClaimActionType.DRAFT_GENERATION_LINE_DECIDED,
                actor, claim.getStatus(), claim.getStatus(), null,
                writeJson(Map.of("generationId", generationId, "accepted", accepted, "excluded", excluded, "reconciled", reconciled))));

        return toResponse(generationRepository.findById(generationId).orElseThrow());
    }

    private String applyOneDecision(MedicalClaim claim, Long generationId, Employee actor,
                                     MedicalClaimDraftGenerationLineDecisionRequest req) {
        MedicalClaimDraftGenerationLine line = lineRepository.findByIdAndGeneration_Id(req.generationLineId(), generationId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Generation line " + req.generationLineId() + " not found on generation " + generationId));
        MedicalClaimDraftGenerationLineDecisionType decisionType;
        try {
            decisionType = MedicalClaimDraftGenerationLineDecisionType.valueOf(req.decision());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessRuleViolationException("decision must be one of "
                    + List.of(MedicalClaimDraftGenerationLineDecisionType.values()));
        }

        Optional<MedicalClaimBillLine> existingOpt = billLineRepository.findByClaim_IdAndExpenseIdentityKey(
                claim.getId(), line.getExpenseIdentityKey());
        MedicalClaimBillLine resultingBillLine = null;

        switch (decisionType) {
            case ACCEPT -> {
                requireReviewConfirmationIfNeeded(line, req);
                MedicalRateCategory category = resolveCategory(line, req.category());
                if (existingOpt.isPresent()) {
                    MedicalClaimBillLine existing = existingOpt.get();
                    if (contentMatchesOriginal(existing, line)) {
                        resultingBillLine = existing; // idempotent no-op: already materialized, nothing changed.
                    } else {
                        throw new BusinessRuleViolationException(
                                "This proposed line differs from one already on your draft from an earlier "
                                        + "generation (bill line " + existing.getId() + ") - use a RECONCILE "
                                        + "decision (KEEP_EXISTING/REPLACE/ADD_SEPARATE), not ACCEPT");
                    }
                } else {
                    resultingBillLine = materializeNewLine(claim, line, category);
                }
            }
            case EXCLUDE -> {
                resultingBillLine = existingOpt.orElse(null); // never removes an already-materialized line.
            }
            case RECONCILE_KEEP_EXISTING -> {
                MedicalClaimBillLine existing = existingOpt.orElseThrow(() -> new BusinessRuleViolationException(
                        "No existing line to reconcile against - use ACCEPT instead"));
                resultingBillLine = existing;
            }
            case RECONCILE_REPLACE -> {
                requireReviewConfirmationIfNeeded(line, req);
                MedicalClaimBillLine existing = existingOpt.orElseThrow(() -> new BusinessRuleViolationException(
                        "No existing line to reconcile against - use ACCEPT instead"));
                MedicalRateCategory category = line.getCategoryHint() != null ? line.getCategoryHint()
                        : (req.category() != null ? req.category() : existing.getCategory());
                existing.setCategory(category);
                existing.setItemName(line.getItemName());
                existing.setClaimedAmount(line.getNetAmount());
                existing.setQuantity(line.getQuantity());
                existing.setUnit(line.getUnit());
                existing.applyGenerationProvenance(line, existing.getExpenseIdentityKey());
                billLineRepository.save(existing);
                recomputeClaimTotal(claim);
                resultingBillLine = existing;
            }
            case RECONCILE_ADD_SEPARATE -> {
                requireReviewConfirmationIfNeeded(line, req);
                MedicalRateCategory category = resolveCategory(line, req.category());
                MedicalClaimBillLine added = new MedicalClaimBillLine(claim, category, line.getItemName(), line.getNetAmount());
                applyLineFields(added, line);
                // Deliberately no expenseIdentityKey - this is an explicit "keep both as separate
                // lines" choice, which must not collide with the unique index on the original key.
                added.applyGenerationProvenance(line, null);
                added = billLineRepository.save(added);
                recomputeClaimTotal(claim);
                resultingBillLine = added;
            }
        }

        MedicalClaimDraftGenerationLineDecision decision = decisionRepository.findByGenerationLine_Id(line.getId()).orElse(null);
        Instant now = Instant.now();
        if (decision == null) {
            decision = new MedicalClaimDraftGenerationLineDecision(line, decisionType, req.category(), actor, now,
                    req.reviewConfirmed(), req.resolutionNote(), resultingBillLine);
            decisionRepository.save(decision);
        } else {
            decision.update(decisionType, req.category(), actor, now, req.reviewConfirmed(), req.resolutionNote(), resultingBillLine);
        }
        return decisionType.name();
    }

    private void requireReviewConfirmationIfNeeded(MedicalClaimDraftGenerationLine line, MedicalClaimDraftGenerationLineDecisionRequest req) {
        if (line.isRequiresReview() && !req.reviewConfirmed()) {
            throw new BusinessRuleViolationException(
                    "Generation line " + line.getId() + " requires explicit review confirmation "
                            + "(low confidence or a reconciliation warning) before it can be accepted");
        }
    }

    private MedicalRateCategory resolveCategory(MedicalClaimDraftGenerationLine line, MedicalRateCategory requested) {
        MedicalRateCategory category = line.getCategoryHint() != null ? line.getCategoryHint() : requested;
        if (category == null) {
            throw new BusinessRuleViolationException(
                    "A category is required for generation line " + line.getId()
                            + " - this evidence type has no automatic mapping, so human review must pick one");
        }
        return category;
    }

    private MedicalClaimBillLine materializeNewLine(MedicalClaim claim, MedicalClaimDraftGenerationLine line, MedicalRateCategory category) {
        MedicalClaimBillLine newLine = new MedicalClaimBillLine(claim, category, line.getItemName(), line.getNetAmount());
        applyLineFields(newLine, line);
        newLine.applyGenerationProvenance(line, line.getExpenseIdentityKey());
        newLine = billLineRepository.save(newLine);
        recomputeClaimTotal(claim);
        return newLine;
    }

    private void applyLineFields(MedicalClaimBillLine billLine, MedicalClaimDraftGenerationLine generationLine) {
        billLine.setProviderName(generationLine.getDocumentResult().getExtractedProviderName());
        billLine.setServiceDate(generationLine.getDocumentResult().getExtractedDocumentDate());
        billLine.setQuantity(generationLine.getQuantity());
        billLine.setUnit(generationLine.getUnit());
        if (generationLine.getWarningCodes() != null) {
            billLine.setRemarks("System-generated; flagged: " + generationLine.getWarningCodes());
        }
    }

    private boolean contentMatchesOriginal(MedicalClaimBillLine existing, MedicalClaimDraftGenerationLine newLine) {
        MedicalClaimDraftGenerationLine original = existing.getSourceGenerationLine();
        if (original == null) {
            return false;
        }
        return bigDecimalEquals(original.getNetAmount(), newLine.getNetAmount())
                && java.util.Objects.equals(original.getItemName(), newLine.getItemName())
                && bigDecimalEquals(original.getQuantity(), newLine.getQuantity())
                && java.util.Objects.equals(original.getUnit(), newLine.getUnit());
    }

    private boolean bigDecimalEquals(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.compareTo(b) == 0;
    }

    private void recomputeClaimTotal(MedicalClaim claim) {
        BigDecimal total = billLineRepository.findByClaim_IdOrderByIdAsc(claim.getId()).stream()
                .map(MedicalClaimBillLine::getClaimedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        claim.setTotalClaimedAmount(total);
        claimRepository.save(claim);
    }

    // =============================================================================================
    // Manual fallback and reads
    // =============================================================================================

    @Transactional
    public void prepareManually(Long claimId, String employeeCode) {
        MedicalClaim claim = claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        Employee actor = requireEmployee(employeeCode);
        claim.setDraftPreparationStatus(MedicalDraftPreparationStatus.MANUAL);
        claim.setManualPrepAcknowledgedAt(Instant.now());
        claim.setManualPrepAcknowledgedByEmployee(actor);
        claimRepository.save(claim);
        actionRepository.save(new MedicalClaimAction(claim, MedicalClaimActionType.DRAFT_PREPARED_MANUALLY,
                actor, claim.getStatus(), claim.getStatus(), null, null));
    }

    @Transactional(readOnly = true)
    public MedicalClaimDraftGenerationResponse latest(Long claimId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        return generationRepository.findTopByClaim_IdOrderByIdDesc(claimId)
                .map(this::toResponse)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public MedicalClaimDraftGenerationResponse get(Long claimId, Long generationId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        MedicalClaimDraftGeneration generation = generationRepository.findById(generationId)
                .filter(g -> g.getClaim().getId().equals(claimId))
                .orElseThrow(() -> new BusinessRuleViolationException("Generation " + generationId + " not found on claim " + claimId));
        return toResponse(generation);
    }

    private MedicalClaimDraftGenerationResponse toResponse(MedicalClaimDraftGeneration generation) {
        if (generation == null) {
            return null;
        }
        List<MedicalClaimDraftGenerationLine> lines = lineRepository.findByGeneration_IdOrderByLineOrdinalAsc(generation.getId());
        List<MedicalClaimDraftGenerationLineResponse> lineResponses = lines.stream()
                .map(l -> MedicalClaimDraftGenerationLineResponse.from(l, decisionRepository.findByGenerationLine_Id(l.getId()).orElse(null)))
                .toList();
        return MedicalClaimDraftGenerationResponse.from(generation, lineResponses);
    }

    // =============================================================================================
    // Abandoned-run recovery sweep (requirement 4: a process crash after creating PENDING must not
    // block the claim behind the partial-unique-index forever)
    // =============================================================================================

    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${hrms.medical.extraction.sweep-delay-ms:60000}")
    @Transactional
    public void sweepAbandonedRuns() {
        List<MedicalClaimDraftGeneration> expired = generationRepository.findByStatusAndPendingDeadlineAtBefore(
                MedicalClaimDraftGenerationStatus.PENDING, Instant.now());
        for (MedicalClaimDraftGeneration generation : expired) {
            generation.fail(Instant.now(), "TIMED_OUT_ABANDONED");
            MedicalClaim claim = generation.getClaim();
            if (claim.getDraftPreparationStatus() == MedicalDraftPreparationStatus.GENERATION_PENDING) {
                claim.setDraftPreparationStatus(MedicalDraftPreparationStatus.DOCUMENT_INTAKE);
                claimRepository.save(claim);
            }
            log.warn("Reaped abandoned medical draft generation {} for claim {} (past its deadline, likely a process restart mid-run)",
                    generation.getId(), claim.getId());
        }
    }

    // =============================================================================================
    // Fingerprint / manifest
    // =============================================================================================

    private String computeFingerprintFromCurrent(MedicalClaim claim, List<MedicalClaimDocument> documents) {
        List<DocSnapshot> snapshots = documents.stream()
                .map(d -> new DocSnapshot(d.getId(), d.getDocumentType(), readBytes(d),
                        d.getEmployeeDocument().getMimeType(), d.getPageStart(), d.getPageEnd()))
                .toList();
        return computeFingerprint(claim, documents, snapshots);
    }

    private String computeFingerprint(MedicalClaim claim, List<MedicalClaimDocument> documents, List<DocSnapshot> snapshots) {
        return sha256Hex(buildManifest(claim, documents) + "|" + hashesOf(snapshots));
    }

    private String hashesOf(List<DocSnapshot> snapshots) {
        return snapshots.stream()
                .sorted(Comparator.comparing(s -> s.documentId))
                .map(s -> s.documentId + ":" + sha256Hex(s.bytes))
                .collect(Collectors.joining(";"));
    }

    private String buildManifest(MedicalClaim claim, List<MedicalClaimDocument> documents) {
        StringBuilder sb = new StringBuilder();
        sb.append("schema=").append(SCHEMA_VERSION)
                .append("|provider=").append(extractionProvider.providerCode())
                .append("|employee=").append(claim.getEmployee().getId())
                .append("|beneficiary=").append(claim.getDependent() != null ? claim.getDependent().getId() : "SELF");
        documents.stream().sorted(Comparator.comparing(MedicalClaimDocument::getId)).forEach(d -> sb.append("|doc:")
                .append(d.getId()).append(':').append(d.getDocumentType())
                .append(':').append(d.getPageStart()).append(':').append(d.getPageEnd())
                .append(':').append(normalize(d.getProviderName())).append(':').append(d.getDocumentDate())
                .append(':').append(normalize(d.getInvoiceNumber())).append(':').append(d.getAmount()));
        return sb.toString();
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String sha256Hex(String value) {
        return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String expenseIdentityKey(Long sourceDocumentId, int lineOrdinal) {
        return "D" + sourceDocumentId + "-L" + lineOrdinal;
    }

    private static int pageCount(MedicalClaimDocument doc) {
        if (doc.getPageStart() != null && doc.getPageEnd() != null) {
            return Math.max(1, doc.getPageEnd() - doc.getPageStart() + 1);
        }
        return 1;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static boolean namesLooselyMatch(String a, String b) {
        String na = normalize(a);
        String nb = normalize(b);
        return na.equals(nb) || na.contains(nb) || nb.contains(na);
    }

    private String beneficiaryName(MedicalClaim claim) {
        if (claim == null) {
            return null;
        }
        EmployeeDependent dependent = claim.getDependent();
        return dependent != null ? dependent.getName() : claim.getEmployee().getFullName();
    }

    private byte[] readBytes(MedicalClaimDocument doc) {
        try {
            return storageService.read(doc.getEmployeeDocument().getFileS3Key());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException("Failed to read stored document " + doc.getId() + " for generation", e);
        }
    }

    private Employee requireEmployee(String employeeCode) {
        return employeeRepository.findByEmployeeCode(employeeCode)
                .orElseThrow(() -> new BusinessRuleViolationException("Employee not found: employee code " + employeeCode));
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null; // Never block a generation/decision over an audit-trail serialization failure.
        }
    }
}
