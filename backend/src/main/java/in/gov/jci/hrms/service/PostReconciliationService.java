package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import in.gov.jci.hrms.dto.ReconciliationApprovalDto;
import in.gov.jci.hrms.dto.ReconciliationClearanceSubmitDto;
import in.gov.jci.hrms.dto.ReconciliationDraftDto;
import in.gov.jci.hrms.dto.ReconciliationEvidenceDto;
import in.gov.jci.hrms.dto.ReconciliationEvidenceResponse;
import in.gov.jci.hrms.dto.ReconciliationHoldSubmitDto;
import in.gov.jci.hrms.dto.ReconciliationRequestResponse;
import in.gov.jci.hrms.entity.PostAuditEvent;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostMasterVersion;
import in.gov.jci.hrms.entity.PostReconciliationEvidence;
import in.gov.jci.hrms.entity.PostReconciliationOutbox;
import in.gov.jci.hrms.entity.PostReconciliationRequest;
import in.gov.jci.hrms.entity.ReconciliationRequestStatus;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMasterVersionRepository;
import in.gov.jci.hrms.repository.PostReconciliationEvidenceRepository;
import in.gov.jci.hrms.repository.PostReconciliationOutboxRepository;
import in.gov.jci.hrms.repository.PostReconciliationRequestRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Map;

/**
 * POST-04 reconciliation change request and FROZEN post workflow.
 *
 * <p>Maker  = HR_ADMIN_PERS (creates draft, submits hold, submits clearance, withdraws).
 * <p>Checker = HR_ADMIN     (approves/rejects hold, approves/rejects clearance).
 *
 * <p>Self-approval is prohibited: hold_reviewed_by and clearance_reviewed_by
 * are compared against submitted_by / clearance_submitted_by at the service layer.
 *
 * <p>A DB partial unique index (V143) enforces at most one active hold per post
 * (states SUBMITTED / HOLD_APPROVED / CLEARANCE_SUBMITTED) as a DB-level backstop
 * complementing the service-layer check.
 *
 * <p>Notification outbox rows are written inside the approval transaction. Fan-out
 * failure must NOT roll back the approval; outbox records are for retry/diagnostics.
 */
@Service
@Transactional(readOnly = true)
public class PostReconciliationService {

    private static final List<ReconciliationRequestStatus> ACTIVE_HOLD_STATUSES =
            List.of(ReconciliationRequestStatus.SUBMITTED,
                    ReconciliationRequestStatus.HOLD_APPROVED,
                    ReconciliationRequestStatus.CLEARANCE_SUBMITTED);

    private final PostReconciliationRequestRepository requestRepository;
    private final PostReconciliationEvidenceRepository evidenceRepository;
    private final PostReconciliationOutboxRepository outboxRepository;
    private final PostMasterRepository postMasterRepository;
    private final PostMasterVersionRepository versionRepository;
    private final PostAuditEventRepository auditEventRepository;
    private final PostIncumbencyRepository incumbencyRepository;
    private final ObjectMapper objectMapper;

    public PostReconciliationService(PostReconciliationRequestRepository requestRepository,
                                      PostReconciliationEvidenceRepository evidenceRepository,
                                      PostReconciliationOutboxRepository outboxRepository,
                                      PostMasterRepository postMasterRepository,
                                      PostMasterVersionRepository versionRepository,
                                      PostAuditEventRepository auditEventRepository,
                                      PostIncumbencyRepository incumbencyRepository,
                                      ObjectMapper objectMapper) {
        this.requestRepository = requestRepository;
        this.evidenceRepository = evidenceRepository;
        this.outboxRepository = outboxRepository;
        this.postMasterRepository = postMasterRepository;
        this.versionRepository = versionRepository;
        this.auditEventRepository = auditEventRepository;
        this.incumbencyRepository = incumbencyRepository;
        this.objectMapper = objectMapper;
    }

    // ----------------------------------------------------------------- Maker: create draft

    @Transactional
    public ReconciliationRequestResponse createDraft(ReconciliationDraftDto dto, String makerUsername) {
        PostMaster post = resolvePost(dto.targetPostId());

        if (post.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            throw new BusinessRuleViolationException(
                    "Post " + post.getPostCode() + " is ABOLISHED and cannot enter the reconciliation workflow.");
        }

        if (requestRepository.existsByTargetPost_IdAndStatusIn(post.getId(), ACTIVE_HOLD_STATUSES)) {
            throw new MasterDataConflictException(
                    "Post " + post.getPostCode() + " already has an active reconciliation hold. "
                            + "Only one active hold is permitted per sanctioned seat.");
        }

        String requestNumber = generateRequestNumber();
        PostReconciliationRequest request = new PostReconciliationRequest(requestNumber, post);
        return ReconciliationRequestResponse.from(requestRepository.save(request));
    }

    // ----------------------------------------------------------------- Maker: submit hold

    @Transactional
    public ReconciliationRequestResponse submitHold(Long requestId,
                                                     ReconciliationHoldSubmitDto dto,
                                                     String makerUsername) {
        PostReconciliationRequest request = findOrThrow(requestId);
        requireStatus(request, ReconciliationRequestStatus.DRAFT, "submitted");

        PostMaster post = request.getTargetPost();
        if (post.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            throw new BusinessRuleViolationException(
                    "Post " + post.getPostCode() + " is ABOLISHED and cannot be frozen.");
        }

        // Service-level duplicate check (DB partial unique index is the backstop)
        if (requestRepository.existsByTargetPost_IdAndStatusIn(post.getId(), ACTIVE_HOLD_STATUSES)) {
            throw new MasterDataConflictException(
                    "Post " + post.getPostCode() + " already has an active reconciliation hold.");
        }

        request.setDiscrepancySummary(dto.discrepancySummary());
        request.setSourceDocRefs(dto.sourceDocRefs());
        request.setRequestedEffectiveDate(dto.requestedEffectiveDate());
        request.setSubmittedBy(makerUsername);
        request.setSubmittedAt(Instant.now());
        request.setStatus(ReconciliationRequestStatus.SUBMITTED);

        try {
            return ReconciliationRequestResponse.from(requestRepository.saveAndFlush(request));
        } catch (DataIntegrityViolationException ex) {
            throw new MasterDataConflictException(
                    "Post " + post.getPostCode() + " already has an active reconciliation hold (concurrent submission detected).");
        }
    }

    // ----------------------------------------------------------------- Checker: approve hold → FROZEN

    @Transactional
    public ReconciliationRequestResponse approveHold(Long requestId,
                                                      ReconciliationApprovalDto dto,
                                                      String checkerUsername) {
        PostReconciliationRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, ReconciliationRequestStatus.SUBMITTED, "hold-approved");
        requireNoSelfApproval(request.getSubmittedBy(), checkerUsername, request.getRequestNumber());

        PostMaster post = request.getTargetPost();
        String beforeState = snapshotJson(post);

        // Freeze the seat; do NOT remove any existing substantive incumbent.
        post.setVacancyStatus(VacancyStatus.FROZEN);
        post.setActiveReconciliationRequestId(request.getId());
        postMasterRepository.saveAndFlush(post);

        request.setHoldReviewedBy(checkerUsername);
        request.setHoldReviewedAt(Instant.now());
        request.setHoldReviewRemarks(dto.remarks());
        request.setStatus(ReconciliationRequestStatus.HOLD_APPROVED);
        requestRepository.saveAndFlush(request);

        recordVersion(post, request.getRequestNumber(), checkerUsername,
                request.getRequestedEffectiveDate() != null
                        ? request.getRequestedEffectiveDate() : LocalDate.now());
        recordAudit(post, "RECON_HOLD_APPROVED", checkerUsername,
                request.getRequestNumber(), beforeState, snapshotJson(post),
                "Post FROZEN under reconciliation " + request.getRequestNumber());
        queueNotification(request, "HOLD_APPROVED");

        return ReconciliationRequestResponse.from(request);
    }

    // ----------------------------------------------------------------- Checker: reject hold

    @Transactional
    public ReconciliationRequestResponse rejectHold(Long requestId,
                                                     ReconciliationApprovalDto dto,
                                                     String checkerUsername) {
        PostReconciliationRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, ReconciliationRequestStatus.SUBMITTED, "hold-rejected");
        requireNoSelfApproval(request.getSubmittedBy(), checkerUsername, request.getRequestNumber());

        request.setHoldReviewedBy(checkerUsername);
        request.setHoldReviewedAt(Instant.now());
        request.setHoldReviewRemarks(dto.remarks());
        request.setStatus(ReconciliationRequestStatus.HOLD_REJECTED);

        // Post status is NOT changed — seat was never frozen.
        recordAudit(request.getTargetPost(), "RECON_HOLD_REJECTED", checkerUsername,
                request.getRequestNumber(), null, null,
                "Reconciliation hold rejected: " + dto.remarks());

        return ReconciliationRequestResponse.from(request);
    }

    // ----------------------------------------------------------------- Maker: submit clearance

    @Transactional
    public ReconciliationRequestResponse submitClearance(Long requestId,
                                                          ReconciliationClearanceSubmitDto dto,
                                                          String makerUsername) {
        PostReconciliationRequest request = findOrThrow(requestId);
        requireStatus(request, ReconciliationRequestStatus.HOLD_APPROVED, "clearance-submitted");

        request.setClearanceReference(dto.clearanceReference());
        request.setClearanceOrderDate(dto.clearanceOrderDate());
        request.setApprovedCorrectionDetails(dto.approvedCorrectionDetails());
        request.setClearanceSubmittedBy(makerUsername);
        request.setClearanceSubmittedAt(Instant.now());
        request.setStatus(ReconciliationRequestStatus.CLEARANCE_SUBMITTED);

        return ReconciliationRequestResponse.from(request);
    }

    // ----------------------------------------------------------------- Checker: approve clearance → OCCUPIED/VACANT

    @Transactional
    public ReconciliationRequestResponse approveClearance(Long requestId,
                                                           ReconciliationApprovalDto dto,
                                                           String checkerUsername) {
        PostReconciliationRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, ReconciliationRequestStatus.CLEARANCE_SUBMITTED, "clearance-approved");
        requireNoSelfApproval(request.getSubmittedBy(), checkerUsername, request.getRequestNumber());

        PostMaster post = request.getTargetPost();
        String beforeState = snapshotJson(post);

        // Restore vacancy status from active substantive incumbent — never guess from request data.
        boolean hasActiveIncumbent = incumbencyRepository.existsByPostIdAndActiveTrue(post.getId());
        VacancyStatus restored = hasActiveIncumbent ? VacancyStatus.OCCUPIED : VacancyStatus.VACANT;
        post.setVacancyStatus(restored);
        post.setActiveReconciliationRequestId(null);
        postMasterRepository.saveAndFlush(post);

        request.setClearanceReviewedBy(checkerUsername);
        request.setClearanceReviewedAt(Instant.now());
        request.setClearanceReviewRemarks(dto.remarks());
        request.setStatus(ReconciliationRequestStatus.CLEARED);
        requestRepository.saveAndFlush(request);

        recordVersion(post, request.getRequestNumber(), checkerUsername,
                request.getClearanceOrderDate() != null
                        ? request.getClearanceOrderDate() : LocalDate.now());
        recordAudit(post, "RECON_CLEARANCE_APPROVED", checkerUsername,
                request.getRequestNumber(), beforeState, snapshotJson(post),
                "Post " + restored + " after reconciliation clearance " + request.getRequestNumber());
        queueNotification(request, "CLEARANCE_APPROVED");

        return ReconciliationRequestResponse.from(request);
    }

    // ----------------------------------------------------------------- Checker: reject clearance

    @Transactional
    public ReconciliationRequestResponse rejectClearance(Long requestId,
                                                          ReconciliationApprovalDto dto,
                                                          String checkerUsername) {
        PostReconciliationRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, ReconciliationRequestStatus.CLEARANCE_SUBMITTED, "clearance-rejected");
        requireNoSelfApproval(request.getSubmittedBy(), checkerUsername, request.getRequestNumber());

        request.setClearanceReviewedBy(checkerUsername);
        request.setClearanceReviewedAt(Instant.now());
        request.setClearanceReviewRemarks(dto.remarks());
        // Clearance rejected → back to HOLD_APPROVED (seat remains FROZEN)
        request.setStatus(ReconciliationRequestStatus.HOLD_APPROVED);

        recordAudit(request.getTargetPost(), "RECON_CLEARANCE_REJECTED", checkerUsername,
                request.getRequestNumber(), null, null,
                "Clearance rejected; post remains FROZEN: " + dto.remarks());

        return ReconciliationRequestResponse.from(request);
    }

    // ----------------------------------------------------------------- Maker: withdraw

    @Transactional
    public ReconciliationRequestResponse withdraw(Long requestId, String makerUsername) {
        PostReconciliationRequest request = findOrThrow(requestId);

        if (request.getStatus() != ReconciliationRequestStatus.DRAFT
                && request.getStatus() != ReconciliationRequestStatus.SUBMITTED) {
            throw new MasterDataValidationException(
                    "Request " + request.getRequestNumber()
                            + " cannot be withdrawn in status " + request.getStatus()
                            + ". Only DRAFT or SUBMITTED requests may be withdrawn.");
        }

        if (request.getSubmittedBy() != null && !request.getSubmittedBy().equals(makerUsername)) {
            throw new BusinessRuleViolationException(
                    "Only the original submitter may withdraw request " + request.getRequestNumber() + ".");
        }

        request.setStatus(ReconciliationRequestStatus.WITHDRAWN);
        // Post status is NOT changed (SUBMITTED means not yet frozen).
        recordAudit(request.getTargetPost(), "RECON_WITHDRAWN", makerUsername,
                request.getRequestNumber(), null, null,
                "Reconciliation request withdrawn by " + makerUsername);

        return ReconciliationRequestResponse.from(request);
    }

    // ----------------------------------------------------------------- Evidence

    @Transactional
    public ReconciliationEvidenceResponse addEvidence(Long requestId,
                                                       ReconciliationEvidenceDto dto,
                                                       String username) {
        PostReconciliationRequest request = findOrThrow(requestId);
        if (request.getStatus() == ReconciliationRequestStatus.CLEARED
                || request.getStatus() == ReconciliationRequestStatus.WITHDRAWN
                || request.getStatus() == ReconciliationRequestStatus.HOLD_REJECTED) {
            throw new MasterDataValidationException(
                    "Cannot add evidence to a request in terminal status " + request.getStatus() + ".");
        }
        PostReconciliationEvidence evidence = new PostReconciliationEvidence(
                request, dto.refType(), dto.refText(), dto.refDate(), dto.notes(), username);
        return ReconciliationEvidenceResponse.from(evidenceRepository.save(evidence));
    }

    public List<ReconciliationEvidenceResponse> listEvidence(Long requestId) {
        findOrThrow(requestId);
        return evidenceRepository.findByRequest_IdOrderByUploadedAtAsc(requestId).stream()
                .map(ReconciliationEvidenceResponse::from)
                .toList();
    }

    // ----------------------------------------------------------------- Reads

    public ReconciliationRequestResponse getById(Long id) {
        return ReconciliationRequestResponse.from(findOrThrow(id));
    }

    public ReconciliationRequestResponse getByRequestNumber(String requestNumber) {
        return ReconciliationRequestResponse.from(
                requestRepository.findByRequestNumber(requestNumber)
                        .orElseThrow(() -> new MasterDataNotFoundException(
                                "ReconciliationRequest with number", requestNumber)));
    }

    public Page<ReconciliationRequestResponse> list(ReconciliationRequestStatus status,
                                                     Long postId,
                                                     String submittedBy,
                                                     Pageable pageable) {
        return requestRepository.search(status, postId, submittedBy, pageable)
                .map(ReconciliationRequestResponse::from);
    }

    // ----------------------------------------------------------------- Private helpers

    private PostReconciliationRequest findOrThrow(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("ReconciliationRequest", id));
    }

    private PostReconciliationRequest findOrThrowWithVersionCheck(Long id, Long expectedVersion) {
        PostReconciliationRequest r = findOrThrow(id);
        if (expectedVersion != null && !expectedVersion.equals(r.getVersion())) {
            throw new ConcurrencyConflictException(
                    "Request " + r.getRequestNumber() + " has been modified concurrently "
                            + "(expected version " + expectedVersion + ", found " + r.getVersion() + ").");
        }
        return r;
    }

    private PostMaster resolvePost(Long id) {
        return postMasterRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Post", id));
    }

    private void requireStatus(PostReconciliationRequest r,
                                ReconciliationRequestStatus expected, String action) {
        if (r.getStatus() != expected) {
            throw new MasterDataValidationException(
                    "Request " + r.getRequestNumber() + " cannot be " + action
                            + " (current status: " + r.getStatus() + ").");
        }
    }

    private void requireNoSelfApproval(String submitter, String checker, String requestNumber) {
        if (submitter != null && submitter.equals(checker)) {
            throw new BusinessRuleViolationException(
                    "Self-approval is not permitted: request " + requestNumber
                            + " was submitted by the same user.");
        }
    }

    private String generateRequestNumber() {
        String prefix = "CR-RECON-" + Year.now().getValue() + "-";
        long seq = requestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }

    private void recordVersion(PostMaster post, String requestRef, String changedBy, LocalDate effectiveFrom) {
        versionRepository.findByPost_IdAndEffectiveToIsNull(post.getId())
                .ifPresent(v -> v.setEffectiveTo(effectiveFrom.minusDays(1)));
        int next = versionRepository.findMaxVersionNumber(post.getId()) + 1;
        versionRepository.save(new PostMasterVersion(
                post, next, effectiveFrom, snapshotJson(post), changedBy, requestRef));
    }

    private void recordAudit(PostMaster post, String eventType, String actor,
                              String requestRef, String before, String after, String remarks) {
        auditEventRepository.save(new PostAuditEvent(post, eventType, actor, requestRef, before, after, remarks));
    }

    private void queueNotification(PostReconciliationRequest request, String eventType) {
        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                    "requestNumber", request.getRequestNumber(),
                    "postId", request.getTargetPost().getId(),
                    "postCode", request.getTargetPost().getPostCode(),
                    "status", request.getStatus().name(),
                    "eventType", eventType
            ));
            // FUNCTIONAL_DIRECTOR is a placeholder recipient code; actual recipients are
            // resolved by the outbox fan-out processor from system configuration.
            outboxRepository.save(new PostReconciliationOutbox(request, eventType, "FUNCTIONAL_DIRECTOR", payload));
        } catch (JsonProcessingException e) {
            // Notification failure must NOT roll back the approval — record and continue.
            outboxRepository.save(new PostReconciliationOutbox(
                    request, eventType, "FUNCTIONAL_DIRECTOR",
                    "{\"error\":\"payload_serialization_failed\"}"));
        }
    }

    private String snapshotJson(PostMaster post) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "id", post.getId() != null ? post.getId() : 0,
                    "postCode", post.getPostCode(),
                    "vacancyStatus", post.getVacancyStatus().name()
            ));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize PostMaster snapshot", e);
        }
    }

    // ── Report export ────────────────────────────────────────────────────────

    public byte[] generateSummaryReportCsv() {
        StringBuilder sb = new StringBuilder();
        sb.append("Request Number,Target Post Code,Target Post Title,Status,Freeze Reason,Submitted By,Submitted At,Hold Reviewed By,Hold Reviewed At,Clearance Reviewed By,Clearance Reviewed At,Created At\n");
        requestRepository.findAll().stream()
                .sorted((a, b) -> a.getCreatedAt().compareTo(b.getCreatedAt()))
                .forEach(r -> {
                    PostMaster post = r.getTargetPost();
                    sb.append(csv(r.getRequestNumber())).append(',')
                      .append(csv(post.getPostCode())).append(',')
                      .append(csv(post.getTitle())).append(',')
                      .append(r.getStatus()).append(',')
                      .append(csv(r.getFreezeReason())).append(',')
                      .append(csv(r.getSubmittedBy())).append(',')
                      .append(r.getSubmittedAt() != null ? r.getSubmittedAt() : "").append(',')
                      .append(csv(r.getHoldReviewedBy())).append(',')
                      .append(r.getHoldReviewedAt() != null ? r.getHoldReviewedAt() : "").append(',')
                      .append(csv(r.getClearanceReviewedBy())).append(',')
                      .append(r.getClearanceReviewedAt() != null ? r.getClearanceReviewedAt() : "").append(',')
                      .append(r.getCreatedAt()).append('\n');
                });
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String csv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
