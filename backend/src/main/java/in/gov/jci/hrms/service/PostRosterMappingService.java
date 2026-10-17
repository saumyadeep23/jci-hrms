package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.EstablishmentSummaryResponse;
import in.gov.jci.hrms.dto.RosterMappingApprovalDto;
import in.gov.jci.hrms.dto.RosterMappingRequestResponse;
import in.gov.jci.hrms.dto.RosterMappingResponse;
import in.gov.jci.hrms.dto.RosterMappingSubmitDto;
import in.gov.jci.hrms.entity.PostAuditEvent;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostRosterMapping;
import in.gov.jci.hrms.entity.PostRosterMappingRequest;
import in.gov.jci.hrms.entity.PostRosterMappingRequestStatus;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostRosterMappingRepository;
import in.gov.jci.hrms.repository.PostRosterMappingRequestRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * POST-06 DoPT Roster mapping maker/checker workflow.
 *
 * <p>Maker  = HR_ADMIN_PERS (POST_ROSTER_SUBMIT): createDraft, submit, withdraw.
 * <p>Checker = HR_ADMIN     (POST_ROSTER_APPROVE): approve, reject.
 *
 * <p>Self-approval is prohibited; ABOLISHED posts block new requests;
 * FROZEN posts block new approvals. One active request per post
 * (DB partial unique index is the backstop).
 *
 * <p>On approval, the prior open-ended mapping is closed
 * (effective_to = new_effective_from − 1 day) and a new mapping row is inserted.
 *
 * <p>The system never calculates, auto-allocates, or infers roster points/categories.
 */
@Service
@Transactional(readOnly = true)
public class PostRosterMappingService {

    private static final List<PostRosterMappingRequestStatus> ACTIVE_REQUEST_STATUSES =
            List.of(PostRosterMappingRequestStatus.DRAFT, PostRosterMappingRequestStatus.SUBMITTED);

    private final PostRosterMappingRequestRepository requestRepository;
    private final PostRosterMappingRepository mappingRepository;
    private final PostMasterRepository postMasterRepository;
    private final PostAuditEventRepository auditEventRepository;
    private final LiaisonOfficerValidationService loValidationService;
    private final EmployeeRepository employeeRepository;
    private final ObjectMapper objectMapper;

    public PostRosterMappingService(PostRosterMappingRequestRepository requestRepository,
                                     PostRosterMappingRepository mappingRepository,
                                     PostMasterRepository postMasterRepository,
                                     PostAuditEventRepository auditEventRepository,
                                     LiaisonOfficerValidationService loValidationService,
                                     EmployeeRepository employeeRepository,
                                     ObjectMapper objectMapper) {
        this.employeeRepository = employeeRepository;
        this.requestRepository = requestRepository;
        this.mappingRepository = mappingRepository;
        this.postMasterRepository = postMasterRepository;
        this.auditEventRepository = auditEventRepository;
        this.loValidationService = loValidationService;
        this.objectMapper = objectMapper;
    }

    // ----------------------------------------------------------------- Maker: create draft

    @Transactional
    public RosterMappingRequestResponse createDraft(Long targetPostId, String makerUsername) {
        PostMaster post = resolvePost(targetPostId);

        if (post.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            throw new BusinessRuleViolationException(
                    "Post " + post.getPostCode() + " is ABOLISHED and cannot have a roster mapping.");
        }

        if (requestRepository.existsByPost_IdAndStatusIn(post.getId(), ACTIVE_REQUEST_STATUSES)) {
            throw new MasterDataConflictException(
                    "Post " + post.getPostCode() + " already has an active roster mapping request. "
                            + "Only one active request is permitted per sanctioned seat.");
        }

        String requestNumber = generateRequestNumber();
        PostRosterMappingRequest request = new PostRosterMappingRequest(requestNumber, post);
        return toResponse(requestRepository.save(request));
    }

    // ----------------------------------------------------------------- Maker: submit

    @Transactional
    public RosterMappingRequestResponse submit(Long requestId,
                                                RosterMappingSubmitDto dto,
                                                String makerUsername) {
        PostRosterMappingRequest request = findOrThrow(requestId);
        requireStatus(request, PostRosterMappingRequestStatus.DRAFT, "submitted");

        PostMaster post = request.getPost();
        if (post.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            throw new BusinessRuleViolationException(
                    "Post " + post.getPostCode() + " is ABOLISHED. Roster mapping cannot proceed.");
        }

        if (dto.liaisonOfficerEmployeeId() != null) {
            loValidationService.assertActiveLiaisonOfficer(
                    dto.liaisonOfficerEmployeeId(), dto.verifiedOn());
        }

        request.setRosterCategory(dto.rosterCategory());
        request.setRosterPointReference(dto.rosterPointReference());
        request.setLiaisonOfficerReference(dto.liaisonOfficerReference());
        request.setLiaisonOfficerEmployeeId(dto.liaisonOfficerEmployeeId());
        request.setVerifiedOn(dto.verifiedOn());
        request.setEffectiveFrom(dto.effectiveFrom());
        request.setSourceOrderReference(dto.sourceOrderReference());
        request.setSourceOrderDate(dto.sourceOrderDate());
        request.setRemarks(dto.remarks());
        request.setSubmittedBy(makerUsername);
        request.setSubmittedAt(Instant.now());
        request.setStatus(PostRosterMappingRequestStatus.SUBMITTED);

        try {
            return toResponse(requestRepository.saveAndFlush(request));
        } catch (DataIntegrityViolationException ex) {
            throw new MasterDataConflictException(
                    "Post " + post.getPostCode()
                            + " already has an active roster mapping request (concurrent submission detected).");
        }
    }

    // ----------------------------------------------------------------- Maker: withdraw

    @Transactional
    public RosterMappingRequestResponse withdraw(Long requestId, String makerUsername) {
        PostRosterMappingRequest request = findOrThrow(requestId);

        if (request.getStatus() != PostRosterMappingRequestStatus.DRAFT
                && request.getStatus() != PostRosterMappingRequestStatus.SUBMITTED) {
            throw new MasterDataValidationException(
                    "Request " + request.getRequestNumber()
                            + " cannot be withdrawn in status " + request.getStatus()
                            + ". Only DRAFT or SUBMITTED requests may be withdrawn.");
        }

        if (request.getSubmittedBy() != null && !request.getSubmittedBy().equals(makerUsername)) {
            throw new BusinessRuleViolationException(
                    "Only the original submitter may withdraw request " + request.getRequestNumber() + ".");
        }

        request.setStatus(PostRosterMappingRequestStatus.WITHDRAWN);
        recordAudit(request.getPost(), "ROSTER_WITHDRAWN", makerUsername,
                request.getRequestNumber(), null, null,
                "Roster mapping request withdrawn by " + makerUsername);

        return toResponse(request);
    }

    // ----------------------------------------------------------------- Checker: approve → mapping created

    @Transactional
    public RosterMappingRequestResponse approve(Long requestId,
                                                 RosterMappingApprovalDto dto,
                                                 String checkerUsername) {
        PostRosterMappingRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, PostRosterMappingRequestStatus.SUBMITTED, "approved");
        requireNoSelfApproval(request.getSubmittedBy(), checkerUsername, request.getRequestNumber());

        PostMaster post = request.getPost();

        if (post.getVacancyStatus() == VacancyStatus.FROZEN) {
            throw new BusinessRuleViolationException(
                    "Post " + post.getPostCode()
                            + " is FROZEN under an active reconciliation hold. "
                            + "New roster mapping approvals are blocked while the post is FROZEN.");
        }
        if (post.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            throw new BusinessRuleViolationException(
                    "Post " + post.getPostCode() + " is ABOLISHED. Roster mapping cannot be approved.");
        }

        LocalDate newEffectiveFrom = request.getEffectiveFrom();

        // Close the current open-ended mapping before creating the new one.
        mappingRepository.findCurrentByPostId(post.getId())
                .ifPresent(prior -> {
                    prior.setEffectiveTo(newEffectiveFrom.minusDays(1));
                    mappingRepository.save(prior);
                });

        PostRosterMapping newMapping = new PostRosterMapping(
                post,
                request,
                request.getRosterCategory(),
                request.getRosterPointReference(),
                request.getLiaisonOfficerReference(),
                request.getLiaisonOfficerEmployeeId(),
                request.getVerifiedOn(),
                newEffectiveFrom,
                request.getSourceOrderReference(),
                request.getSourceOrderDate(),
                checkerUsername);
        mappingRepository.save(newMapping);

        request.setReviewedBy(checkerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(dto.remarks());
        request.setStatus(PostRosterMappingRequestStatus.APPROVED);

        recordAudit(post, "ROSTER_MAPPING_APPROVED", checkerUsername,
                request.getRequestNumber(), null,
                snapshotJson(Map.of(
                        "rosterCategory", request.getRosterCategory(),
                        "rosterPointReference", request.getRosterPointReference(),
                        "effectiveFrom", newEffectiveFrom.toString())),
                "Roster mapping approved; new mapping effective " + newEffectiveFrom);

        return toResponse(request);
    }

    // ----------------------------------------------------------------- Checker: reject

    @Transactional
    public RosterMappingRequestResponse reject(Long requestId,
                                                RosterMappingApprovalDto dto,
                                                String checkerUsername) {
        PostRosterMappingRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, PostRosterMappingRequestStatus.SUBMITTED, "rejected");
        requireNoSelfApproval(request.getSubmittedBy(), checkerUsername, request.getRequestNumber());

        request.setReviewedBy(checkerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(dto.remarks());
        request.setStatus(PostRosterMappingRequestStatus.REJECTED);

        recordAudit(request.getPost(), "ROSTER_MAPPING_REJECTED", checkerUsername,
                request.getRequestNumber(), null, null,
                "Roster mapping request rejected: " + dto.remarks());

        return toResponse(request);
    }

    // ----------------------------------------------------------------- Reads: requests

    public RosterMappingRequestResponse getRequestById(Long id) {
        return toResponse(findOrThrow(id));
    }

    public Page<RosterMappingRequestResponse> listRequests(
            PostRosterMappingRequestStatus status, Pageable pageable) {
        if (status != null) {
            return requestRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
                    .map(this::toResponse);
        }
        return requestRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(this::toResponse);
    }

    public Page<RosterMappingRequestResponse> listRequestsByPost(Long postId, Pageable pageable) {
        resolvePost(postId);
        return requestRepository.findByPost_IdOrderByCreatedAtDesc(postId, pageable)
                .map(this::toResponse);
    }

    // ----------------------------------------------------------------- Reads: mappings

    public RosterMappingResponse getCurrentMapping(Long postId) {
        resolvePost(postId);
        return mappingRepository.findCurrentByPostId(postId)
                .map(this::toResponse)
                .orElseThrow(() -> new MasterDataNotFoundException(
                        "No current roster mapping found for post", postId));
    }

    public RosterMappingResponse getMappingAsOf(Long postId, LocalDate asOf) {
        resolvePost(postId);
        return mappingRepository.findByPostIdAsOf(postId, asOf)
                .map(this::toResponse)
                .orElseThrow(() -> new MasterDataNotFoundException(
                        "No roster mapping found for post " + postId + " as of " + asOf, postId));
    }

    public List<RosterMappingResponse> getMappingHistory(Long postId) {
        resolvePost(postId);
        return mappingRepository.findHistoryByPostId(postId).stream()
                .map(this::toResponse)
                .toList();
    }

    public Page<RosterMappingResponse> getCurrentRegister(Pageable pageable) {
        return mappingRepository.findCurrentRegister(pageable).map(this::toResponse);
    }

    public Page<RosterMappingResponse> getRegisterAsOf(LocalDate asOf, Pageable pageable) {
        return mappingRepository.findRegisterAsOf(asOf, pageable).map(this::toResponse);
    }

    // ----------------------------------------------------------------- Establishment summary

    public EstablishmentSummaryResponse getEstablishmentSummary() {
        List<Object[]> rows = mappingRepository.findEstablishmentSummaryCounts();

        // Build per-category counts. category → status → count
        Map<String, Map<String, Long>> byCat = new LinkedHashMap<>();
        long totalSanctioned = 0;
        long totalOccupied = 0;
        long totalAssignableVacant = 0;
        long totalFrozen = 0;
        long totalAbolished = 0;

        for (Object[] row : rows) {
            String category = (String) row[0];
            String statusName = ((Enum<?>) row[1]).name();
            long cnt = ((Number) row[2]).longValue();

            byCat.computeIfAbsent(category, k -> new HashMap<>())
                 .merge(statusName, cnt, Long::sum);

            totalSanctioned += cnt;
            switch (statusName) {
                case "OCCUPIED"  -> totalOccupied += cnt;
                case "VACANT"    -> totalAssignableVacant += cnt;
                case "FROZEN"    -> totalFrozen += cnt;
                case "ABOLISHED" -> totalAbolished += cnt;
            }
        }

        List<EstablishmentSummaryResponse.CategoryBreakdown> breakdown = new ArrayList<>();
        for (Map.Entry<String, Map<String, Long>> entry : byCat.entrySet()) {
            Map<String, Long> s = entry.getValue();
            long catTotal = s.values().stream().mapToLong(Long::longValue).sum();
            breakdown.add(new EstablishmentSummaryResponse.CategoryBreakdown(
                    entry.getKey(),
                    catTotal,
                    s.getOrDefault("OCCUPIED", 0L),
                    s.getOrDefault("VACANT", 0L),
                    s.getOrDefault("FROZEN", 0L),
                    s.getOrDefault("ABOLISHED", 0L)));
        }

        return new EstablishmentSummaryResponse(
                totalSanctioned, totalOccupied, totalAssignableVacant,
                totalFrozen, totalAbolished, breakdown);
    }

    // ----------------------------------------------------------------- Metrics (for dashboard panel)

    public long countPendingRequests() {
        return requestRepository.countByStatus(PostRosterMappingRequestStatus.SUBMITTED);
    }

    // ----------------------------------------------------------------- Private helpers

    /** Adds the cited Liaison Officer's employee code/name so screens never have to show the stored numeric id. */
    private RosterMappingRequestResponse toResponse(PostRosterMappingRequest r) {
        RosterMappingRequestResponse base = RosterMappingRequestResponse.from(r);
        if (r.getLiaisonOfficerEmployeeId() == null) return base;
        return employeeRepository.findById(r.getLiaisonOfficerEmployeeId())
                .map(e -> base.withLiaisonOfficer(e.getEmployeeCode(), e.getFullName()))
                .orElse(base);
    }

    private RosterMappingResponse toResponse(PostRosterMapping m) {
        RosterMappingResponse base = RosterMappingResponse.from(m);
        if (m.getLiaisonOfficerEmployeeId() == null) return base;
        return employeeRepository.findById(m.getLiaisonOfficerEmployeeId())
                .map(e -> base.withLiaisonOfficer(e.getEmployeeCode(), e.getFullName()))
                .orElse(base);
    }

    private PostRosterMappingRequest findOrThrow(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("RosterMappingRequest", id));
    }

    private PostRosterMappingRequest findOrThrowWithVersionCheck(Long id, Long expectedVersion) {
        PostRosterMappingRequest r = requestRepository.findByIdWithLock(id)
                .orElseThrow(() -> new MasterDataNotFoundException("RosterMappingRequest", id));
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

    private void requireStatus(PostRosterMappingRequest r,
                                PostRosterMappingRequestStatus expected, String action) {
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
        String prefix = "CR-ROSTER-" + Year.now().getValue() + "-";
        long seq = requestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }

    private void recordAudit(PostMaster post, String eventType, String actor,
                              String requestRef, String before, String after, String remarks) {
        auditEventRepository.save(new PostAuditEvent(post, eventType, actor, requestRef, before, after, remarks));
    }

    private String snapshotJson(Map<String, ?> data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize roster snapshot", e);
        }
    }
}
