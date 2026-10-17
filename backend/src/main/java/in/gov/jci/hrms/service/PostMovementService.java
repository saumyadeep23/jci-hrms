package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.IncumbencyHistoryResponse;
import in.gov.jci.hrms.dto.MovementApprovalDto;
import in.gov.jci.hrms.dto.MovementRequestResponse;
import in.gov.jci.hrms.dto.MovementSubmitDto;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostMovementEvent;
import in.gov.jci.hrms.entity.PostMovementRequest;
import in.gov.jci.hrms.entity.PostMovementRequestStatus;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMovementEventRepository;
import in.gov.jci.hrms.repository.PostMovementRequestRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * POST-07 movement maker/checker workflow.
 *
 * <p>Maker  = HR_ADMIN_PERS (POST_MOVEMENT_SUBMIT): createDraft, submit, withdraw.
 * <p>Checker = HR_ADMIN     (POST_MOVEMENT_APPROVE): approve, reject, cancel, activate.
 *
 * <p>Substantive movements (JOINING_POSTING, TRANSFER, PROMOTION, RELEASE) consume or
 * release vacancy capacity and are subject to single-active-per-employee constraints.
 * Non-substantive (ADDITIONAL_CHARGE, ACTING, LOOK_AFTER) do not alter vacancy counts.
 *
 * <p>Transfer approval/activation is atomic: source release and destination posting
 * either both succeed or both fail within a single transaction.
 *
 * <p>Future-dated approvals: destination post is marked APPROVED_PENDING. Activation
 * (checker-triggered or scheduled) processes the incumbency changes on or after effective date.
 */
@Service
@Transactional(readOnly = true)
public class PostMovementService {

    private static final List<PostMovementRequestStatus> ACTIVE_STATUSES =
            List.of(PostMovementRequestStatus.DRAFT, PostMovementRequestStatus.SUBMITTED,
                    PostMovementRequestStatus.APPROVED);

    private final PostMovementRequestRepository requestRepository;
    private final PostMovementEventRepository eventRepository;
    private final PostMasterRepository postMasterRepository;
    private final PostIncumbencyRepository incumbencyRepository;
    private final EmployeeRepository employeeRepository;
    private final ObjectMapper objectMapper;
    private final Post09MovementEventProcessor post09Processor;
    private final Post10ServiceBookEventProcessor post10Processor;

    public PostMovementService(PostMovementRequestRepository requestRepository,
                                PostMovementEventRepository eventRepository,
                                PostMasterRepository postMasterRepository,
                                PostIncumbencyRepository incumbencyRepository,
                                EmployeeRepository employeeRepository,
                                ObjectMapper objectMapper,
                                Post09MovementEventProcessor post09Processor,
                                Post10ServiceBookEventProcessor post10Processor) {
        this.requestRepository = requestRepository;
        this.eventRepository = eventRepository;
        this.postMasterRepository = postMasterRepository;
        this.incumbencyRepository = incumbencyRepository;
        this.employeeRepository = employeeRepository;
        this.objectMapper = objectMapper;
        this.post09Processor = post09Processor;
        this.post10Processor = post10Processor;
    }

    // ================================================================ read operations

    public MovementRequestResponse getById(Long id) {
        return toResponse(load(id));
    }

    public Page<MovementRequestResponse> listRequests(List<PostMovementRequestStatus> statuses, Pageable pageable) {
        if (statuses == null || statuses.isEmpty()) {
            return requestRepository.findAll(pageable).map(this::toResponse);
        }
        return requestRepository.findByStatusIn(statuses, pageable).map(this::toResponse);
    }

    public Page<MovementRequestResponse> listByEmployee(Long employeeId, Pageable pageable) {
        return requestRepository.findByEmployee_Id(employeeId, pageable).map(this::toResponse);
    }

    public Page<MovementRequestResponse> listByPost(Long postId, Pageable pageable) {
        return requestRepository.findBySourcePost_IdOrDestinationPost_Id(postId, postId, pageable)
                .map(this::toResponse);
    }

    public List<IncumbencyHistoryResponse> getIncumbencyByPost(Long postId) {
        return incumbencyRepository.findByPostIdOrderByStartDateDesc(postId)
                .stream().map(this::toIncumbencyResponse).toList();
    }

    public List<IncumbencyHistoryResponse> getIncumbencyByEmployee(Long employeeId) {
        return incumbencyRepository.findByEmployeeId(employeeId)
                .stream().map(this::toIncumbencyResponse).toList();
    }

    // ================================================================ maker actions

    @Transactional
    public MovementRequestResponse createDraft(PostMovementType movementType, Long employeeId,
                                                Long sourcePostId, Long destinationPostId,
                                                String createdByUsername) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));

        PostMaster sourcePost = sourcePostId != null
                ? loadPost(sourcePostId) : null;
        PostMaster destinationPost = destinationPostId != null
                ? loadPost(destinationPostId) : null;

        validatePostRefs(movementType, sourcePost, destinationPost);
        assertNoActiveSubstantiveRequest(employeeId, movementType);

        if (sourcePost != null && sourcePost.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            throw new BusinessRuleViolationException(
                    "Source post " + sourcePost.getPostCode() + " is ABOLISHED; no movement requests are allowed");
        }
        if (destinationPost != null && destinationPost.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            throw new BusinessRuleViolationException(
                    "Destination post " + destinationPost.getPostCode() + " is ABOLISHED; no movement requests are allowed");
        }

        assertNonSubstantiveDestinationEligibility(movementType, destinationPost);

        String reqNum = generateRequestNumber();
        PostMovementRequest req = new PostMovementRequest(reqNum, movementType, employee, sourcePost, destinationPost);

        try {
            req = requestRepository.saveAndFlush(req);
        } catch (DataIntegrityViolationException ex) {
            throw new MasterDataConflictException(
                    "A conflicting active substantive movement request already exists for this employee");
        }

        emitEvent(req, "DRAFTED", createdByUsername);
        return toResponse(req);
    }

    /** Release 09's narrow reservation bridge; all incumbency work remains in POST-07. */
    @Transactional
    public MovementRequestResponse executeReservedPromotion(Long employeeId, Long sourcePostId,
                                                              Long targetPostId, LocalDate effectiveDate,
                                                              String orderReference, String submittedBy,
                                                              String approvedBy) {
        PostMaster target = loadPost(targetPostId);
        if (target.getVacancyStatus() == VacancyStatus.RESERVED_FOR_PROMOTION) {
            target.setVacancyStatus(VacancyStatus.VACANT);
            postMasterRepository.saveAndFlush(target);
        }
        MovementRequestResponse draft = createDraft(PostMovementType.PROMOTION, employeeId,
                sourcePostId, targetPostId, submittedBy);
        submit(draft.id(), new MovementSubmitDto(PostMovementType.PROMOTION, employeeId, sourcePostId,
                targetPostId, effectiveDate, orderReference, LocalDate.now(), "R&P promotion", "Release 09"), submittedBy);
        return approve(draft.id(), new MovementApprovalDto(draft.version() + 1, "Release 09 execution"), approvedBy);
    }

    @Transactional
    public MovementRequestResponse submit(Long id, MovementSubmitDto dto, String submittedByEmail) {
        PostMovementRequest req = load(id);
        if (req.getStatus() != PostMovementRequestStatus.DRAFT) {
            throw new BusinessRuleViolationException(
                    "Movement request " + req.getRequestNumber() + " is not in DRAFT status");
        }

        PostMaster sourcePost = dto.sourcePostId() != null ? loadPost(dto.sourcePostId()) : req.getSourcePost();
        PostMaster destinationPost = dto.destinationPostId() != null ? loadPost(dto.destinationPostId()) : req.getDestinationPost();

        validatePostRefs(dto.movementType(), sourcePost, destinationPost);
        assertDestinationEligibility(dto.movementType(), destinationPost);
        assertNonSubstantiveDestinationEligibility(dto.movementType(), destinationPost);
        assertSourceHasActiveSubstantive(dto.movementType(), sourcePost, dto.employeeId());

        req.setSourcePost(sourcePost);
        req.setDestinationPost(destinationPost);
        req.setEffectiveDate(dto.effectiveDate());
        req.setOrderReference(dto.orderReference());
        req.setOrderDate(dto.orderDate());
        req.setReason(dto.reason());
        req.setRemarks(dto.remarks());
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy(submittedByEmail);
        req.setSubmittedAt(Instant.now());

        req = requestRepository.saveAndFlush(req);
        emitEvent(req, "SUBMITTED", submittedByEmail);
        return toResponse(req);
    }

    @Transactional
    public MovementRequestResponse withdraw(Long id, String actorEmail) {
        PostMovementRequest req = load(id);
        if (req.getStatus() != PostMovementRequestStatus.DRAFT
                && req.getStatus() != PostMovementRequestStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Only DRAFT or SUBMITTED requests can be withdrawn; current status: " + req.getStatus());
        }
        req.setStatus(PostMovementRequestStatus.WITHDRAWN);
        req = requestRepository.saveAndFlush(req);
        emitEvent(req, "WITHDRAWN", actorEmail);
        return toResponse(req);
    }

    // ================================================================ checker actions

    @Transactional
    public MovementRequestResponse approve(Long id, MovementApprovalDto dto, String approverEmail) {
        PostMovementRequest req = requestRepository.findByIdWithLock(id)
                .orElseThrow(() -> new MasterDataNotFoundException("MovementRequest", id));

        if (req.getStatus() != PostMovementRequestStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Only SUBMITTED requests can be approved; current status: " + req.getStatus());
        }
        if (approverEmail != null && approverEmail.equals(req.getSubmittedBy())) {
            throw new BusinessRuleViolationException("Self-approval is not permitted");
        }
        assertVersionMatch(req, dto.expectedVersion());

        req.setReviewedBy(approverEmail);
        req.setReviewedAt(Instant.now());
        req.setReviewRemarks(dto.remarks());

        LocalDate today = LocalDate.now();
        if (req.getEffectiveDate() != null && !req.getEffectiveDate().isAfter(today)) {
            processActivation(req, approverEmail);
        } else {
            req.setStatus(PostMovementRequestStatus.APPROVED);
            markDestinationApprovedPending(req);
            req = requestRepository.saveAndFlush(req);
            emitEvent(req, "APPROVED", approverEmail);
        }
        return toResponse(req);
    }

    @Transactional
    public MovementRequestResponse reject(Long id, MovementApprovalDto dto, String reviewerEmail) {
        PostMovementRequest req = load(id);
        if (req.getStatus() != PostMovementRequestStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Only SUBMITTED requests can be rejected; current status: " + req.getStatus());
        }
        if (reviewerEmail != null && reviewerEmail.equals(req.getSubmittedBy())) {
            throw new BusinessRuleViolationException("Self-approval is not permitted");
        }
        assertVersionMatch(req, dto.expectedVersion());

        req.setStatus(PostMovementRequestStatus.REJECTED);
        req.setReviewedBy(reviewerEmail);
        req.setReviewedAt(Instant.now());
        req.setReviewRemarks(dto.remarks());

        req = requestRepository.saveAndFlush(req);
        emitEvent(req, "REJECTED", reviewerEmail);
        return toResponse(req);
    }

    @Transactional
    public MovementRequestResponse cancel(Long id, String remarks, String actorEmail) {
        PostMovementRequest req = requestRepository.findByIdWithLock(id)
                .orElseThrow(() -> new MasterDataNotFoundException("MovementRequest", id));

        if (req.getStatus() != PostMovementRequestStatus.APPROVED) {
            throw new BusinessRuleViolationException(
                    "Only APPROVED (future-dated) requests can be cancelled; current status: " + req.getStatus());
        }

        reverseApprovedPending(req);

        req.setStatus(PostMovementRequestStatus.CANCELLED);
        req.setReviewRemarks(remarks);
        req = requestRepository.saveAndFlush(req);
        emitEvent(req, "CANCELLED", actorEmail);
        return toResponse(req);
    }

    @Transactional
    public MovementRequestResponse activate(Long id, String actorEmail) {
        PostMovementRequest req = requestRepository.findByIdWithLock(id)
                .orElseThrow(() -> new MasterDataNotFoundException("MovementRequest", id));

        if (req.getStatus() != PostMovementRequestStatus.APPROVED) {
            throw new BusinessRuleViolationException(
                    "Only APPROVED requests can be activated; current status: " + req.getStatus());
        }
        if (req.getEffectiveDate() != null && req.getEffectiveDate().isAfter(LocalDate.now())) {
            throw new BusinessRuleViolationException(
                    "Effective date " + req.getEffectiveDate() + " is still in the future; cannot activate yet");
        }

        processActivation(req, actorEmail);
        return toResponse(req);
    }

    public long countPendingRequests() {
        return requestRepository.countByRequestNumberStartingWith("CR-MVT-");
    }

    // ================================================================ internal helpers

    private void processActivation(PostMovementRequest req, String actor) {
        PostMaster sourcePost = req.getSourcePost();
        PostMaster destinationPost = req.getDestinationPost();
        LocalDate effectiveDate = req.getEffectiveDate() != null ? req.getEffectiveDate() : LocalDate.now();
        PostMovementType type = req.getMovementType();
        Employee employee = req.getEmployee();

        // A joining/posting creates a substantive incumbency without closing a
        // source seat.  Do not let that reach the database's one-active-
        // substantive-incumbency constraint: an employee already posted to a
        // seat must be moved through the TRANSFER workflow instead.
        if (type == PostMovementType.JOINING_POSTING) {
            var activeSubstantive = incumbencyRepository.findByEmployeeIdAndActiveTrue(employee.getId())
                    .stream()
                    .filter(inc -> inc.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                    .findFirst();
            if (activeSubstantive.isPresent()) {
                throw new BusinessRuleViolationException(
                        "Employee already has an active substantive posting on post "
                                + activeSubstantive.get().getPost().getPostCode()
                                + ". Submit a TRANSFER request to move the employee to the destination post.");
            }
        }

        // Re-validate destination is still eligible (could have changed since approval)
        if (type.isSubstantive() && destinationPost != null) {
            VacancyStatus destStatus = destinationPost.getVacancyStatus();
            if (destStatus == VacancyStatus.FROZEN || destStatus == VacancyStatus.ABOLISHED
                    || destStatus == VacancyStatus.OCCUPIED) {
                req.setStatus(PostMovementRequestStatus.APPROVED);
                requestRepository.saveAndFlush(req);
                emitEvent(req, "BLOCKED", actor);
                throw new BusinessRuleViolationException(
                        "Destination post " + destinationPost.getPostCode()
                        + " is no longer eligible (" + destStatus + "); request retained in APPROVED state");
            }
        }

        // Close source substantive incumbency.
        // closeActiveIncumbency uses @Modifying(clearAutomatically=true), which clears the JPA
        // L1 cache after the bulk UPDATE and detaches all currently-loaded proxy objects (sourcePost,
        // destinationPost, employee).  Capture their primary-key IDs before the call — Hibernate can
        // return an ID from a proxy without initialising it — then reload the entities afterward.
        if (type.requiresSource() && sourcePost != null) {
            Long srcId = sourcePost.getId();
            Long destId = destinationPost != null ? destinationPost.getId() : null;
            Long empId = employee.getId();
            incumbencyRepository.closeActiveIncumbency(empId, effectiveDate.minusDays(1));
            // Reload after L1-cache clear
            sourcePost = postMasterRepository.findById(srcId)
                    .orElseThrow(() -> new MasterDataNotFoundException("PostMaster", srcId));
            if (destId != null) {
                destinationPost = postMasterRepository.findById(destId)
                        .orElseThrow(() -> new MasterDataNotFoundException("PostMaster", destId));
            }
            employee = employeeRepository.findById(empId)
                    .orElseThrow(() -> new MasterDataNotFoundException("Employee", empId));
            // Release source vacancy unless FROZEN
            if (sourcePost.getVacancyStatus() != VacancyStatus.FROZEN
                    && type != PostMovementType.PROMOTION) {
                sourcePost.setVacancyStatus(VacancyStatus.VACANT);
                postMasterRepository.save(sourcePost);
            }
        }

        // Open destination incumbency
        if (type.requiresDestination() && destinationPost != null) {
            AssignmentType assignmentType = resolveAssignmentType(type);
            PostIncumbency newIncumbency = new PostIncumbency(destinationPost, employee, assignmentType, effectiveDate);
            newIncumbency.setOrderReference(req.getOrderReference());
            newIncumbency.setMovementRequestId(req.getId());
            incumbencyRepository.save(newIncumbency);

            if (type.isSubstantive()) {
                destinationPost.setVacancyStatus(VacancyStatus.OCCUPIED);
                postMasterRepository.save(destinationPost);
            }
        } else if (type == PostMovementType.RELEASE && sourcePost != null) {
            // Release-only: no destination; source already handled above
        }

        req.setStatus(PostMovementRequestStatus.EFFECTIVE);
        requestRepository.saveAndFlush(req);
        PostMovementEvent effectiveEvent = emitEvent(req, "EFFECTIVE", actor);
        post09Processor.process(effectiveEvent.getId());
        post10Processor.process(effectiveEvent.getId());
    }

    private AssignmentType resolveAssignmentType(PostMovementType type) {
        return switch (type) {
            case JOINING_POSTING, TRANSFER, PROMOTION -> AssignmentType.SUBSTANTIVE;
            case ADDITIONAL_CHARGE -> AssignmentType.ADDITIONAL_CHARGE;
            case ACTING -> AssignmentType.ACTING;
            case LOOK_AFTER -> AssignmentType.LOOK_AFTER;
            case RELEASE -> AssignmentType.SUBSTANTIVE; // won't be used but keeps compiler happy
        };
    }

    private void markDestinationApprovedPending(PostMovementRequest req) {
        if (req.getMovementType().isSubstantive() && req.getDestinationPost() != null) {
            PostMaster dest = req.getDestinationPost();
            if (dest.getVacancyStatus() == VacancyStatus.VACANT) {
                dest.setVacancyStatus(VacancyStatus.APPROVED_PENDING);
                postMasterRepository.save(dest);
            }
        }
    }

    private void reverseApprovedPending(PostMovementRequest req) {
        if (req.getMovementType().isSubstantive() && req.getDestinationPost() != null) {
            PostMaster dest = req.getDestinationPost();
            if (dest.getVacancyStatus() == VacancyStatus.APPROVED_PENDING) {
                dest.setVacancyStatus(VacancyStatus.VACANT);
                postMasterRepository.save(dest);
            }
        }
    }

    private void validatePostRefs(PostMovementType type, PostMaster sourcePost, PostMaster destinationPost) {
        if (type.requiresDestination() && destinationPost == null) {
            throw new BusinessRuleViolationException(type + " movement requires a destination post");
        }
        if (type.requiresSource() && sourcePost == null) {
            throw new BusinessRuleViolationException(type + " movement requires a source post");
        }
        if (type == PostMovementType.RELEASE && destinationPost != null) {
            throw new BusinessRuleViolationException("RELEASE movement must not specify a destination post");
        }
    }

    private void assertDestinationEligibility(PostMovementType type, PostMaster destinationPost) {
        if (!type.isSubstantive() || destinationPost == null) return;
        VacancyStatus status = destinationPost.getVacancyStatus();
        if (status != VacancyStatus.VACANT) {
            throw new BusinessRuleViolationException(
                    "Destination post " + destinationPost.getPostCode()
                    + " is not eligible for a new substantive posting (current status: " + status + ")");
        }
    }

    /**
     * Acting / Additional Charge / Look After never consume vacancy, so a VACANT or OCCUPIED seat is fine -
     * but a FROZEN (audit hold), ABOLISHED or APPROVED_PENDING (reserved for a future substantive movement) seat is not.
     */
    private void assertNonSubstantiveDestinationEligibility(PostMovementType type, PostMaster destinationPost) {
        if (type.isSubstantive() || destinationPost == null) return;
        VacancyStatus status = destinationPost.getVacancyStatus();
        if (status == VacancyStatus.FROZEN || status == VacancyStatus.ABOLISHED
                || status == VacancyStatus.APPROVED_PENDING) {
            throw new BusinessRuleViolationException(
                    "Destination post " + destinationPost.getPostCode() + " is not eligible for a "
                    + type + " assignment (current status: " + status + ")");
        }
    }

    private void assertSourceHasActiveSubstantive(PostMovementType type, PostMaster sourcePost, Long employeeId) {
        if (!type.requiresSource() || sourcePost == null) return;
        boolean hasActive = incumbencyRepository.findByPostIdAndActiveTrue(sourcePost.getId())
                .stream().anyMatch(inc -> inc.getAssignmentType() == AssignmentType.SUBSTANTIVE
                        && inc.getEmployee().getId().equals(employeeId));
        if (!hasActive) {
            throw new BusinessRuleViolationException(
                    "Employee does not have an active SUBSTANTIVE assignment on source post "
                    + sourcePost.getPostCode());
        }
    }

    private void assertNoActiveSubstantiveRequest(Long employeeId, PostMovementType type) {
        if (!type.isSubstantive()) return;
        List<PostMovementRequest> active = requestRepository
                .findByEmployee_IdAndStatusIn(employeeId, ACTIVE_STATUSES);
        boolean hasActiveSubstantive = active.stream()
                .anyMatch(r -> r.getMovementType().isSubstantive());
        if (hasActiveSubstantive) {
            throw new MasterDataConflictException(
                    "Employee already has an active substantive movement request in progress");
        }
    }

    private void assertVersionMatch(PostMovementRequest req, Long expectedVersion) {
        if (expectedVersion != null && !expectedVersion.equals(req.getVersion())) {
            throw new ConcurrencyConflictException(
                    "Movement request " + req.getRequestNumber()
                    + " was modified concurrently; reload and retry");
        }
    }

    private PostMovementRequest load(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("MovementRequest", id));
    }

    private PostMaster loadPost(Long id) {
        return postMasterRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("PostMaster", id));
    }

    private String generateRequestNumber() {
        String prefix = "CR-MVT-" + Year.now().getValue() + "-";
        long seq = requestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }

    private PostMovementEvent emitEvent(PostMovementRequest req, String eventType, String actor) {
        PostMovementEvent event = new PostMovementEvent(
                req, eventType,
                req.getEmployee().getId(),
                req.getSourcePost() != null ? req.getSourcePost().getId() : null,
                req.getDestinationPost() != null ? req.getDestinationPost().getId() : null,
                req.getEffectiveDate(),
                actor,
                toJson(req));
        return eventRepository.save(event);
    }

    private String toJson(PostMovementRequest req) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestNumber", req.getRequestNumber());
        payload.put("movementType", req.getMovementType());
        payload.put("status", req.getStatus());
        payload.put("employeeId", req.getEmployee().getId());
        payload.put("sourcePostId", req.getSourcePost() != null ? req.getSourcePost().getId() : null);
        payload.put("destinationPostId", req.getDestinationPost() != null ? req.getDestinationPost().getId() : null);
        payload.put("effectiveDate", req.getEffectiveDate());
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    // ================================================================ response mappers

    MovementRequestResponse toResponse(PostMovementRequest req) {
        Employee emp = req.getEmployee();
        PostMaster src = req.getSourcePost();
        PostMaster dest = req.getDestinationPost();
        return new MovementRequestResponse(
                req.getId(),
                req.getRequestNumber(),
                req.getMovementType(),
                req.getStatus(),
                emp.getId(),
                emp.getEmployeeCode(),
                emp.getFullName(),
                src != null ? src.getId() : null,
                src != null ? src.getPostCode() : null,
                src != null ? src.getTitle() : null,
                dest != null ? dest.getId() : null,
                dest != null ? dest.getPostCode() : null,
                dest != null ? dest.getTitle() : null,
                req.getEffectiveDate(),
                req.getOrderReference(),
                req.getOrderDate(),
                req.getReason(),
                req.getRemarks(),
                req.getSubmittedBy(),
                req.getSubmittedAt(),
                req.getReviewedBy(),
                req.getReviewedAt(),
                req.getReviewRemarks(),
                req.getVersion(),
                req.getCreatedAt(),
                req.getUpdatedAt(),
                src != null ? src.getBusinessPostCode() : null,
                dest != null ? dest.getBusinessPostCode() : null);
    }

    private IncumbencyHistoryResponse toIncumbencyResponse(PostIncumbency inc) {
        PostMaster post = inc.getPost();
        Employee emp = inc.getEmployee();
        return new IncumbencyHistoryResponse(
                inc.getId(),
                post.getId(),
                post.getPostCode(),
                post.getTitle(),
                emp.getId(),
                emp.getEmployeeCode(),
                emp.getFullName(),
                inc.getAssignmentType(),
                inc.getStartDate(),
                inc.getEndDate(),
                inc.getOrderReference(),
                inc.getMovementRequestId(),
                inc.isActive(),
                inc.getCreatedAt(),
                post.getBusinessPostCode(),
                inc.getMovementRequestId() == null ? null
                        : requestRepository.findById(inc.getMovementRequestId())
                                .map(PostMovementRequest::getRequestNumber).orElse(null));
    }
}
