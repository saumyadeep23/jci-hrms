package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationApprovalDto;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationRequestResponse;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationResponse;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationSubmitDto;
import in.gov.jci.hrms.dto.PostAuthorityResolutionResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.PostAuditEvent;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequest;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestType;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRequestRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Map;

/**
 * POST-08 Post Authority Management maker/checker workflow.
 *
 * <p>Maker  = HR_ADMIN_PERS (POST_AUTHORITY_SUBMIT): createDraft, submit, withdraw.
 * <p>Checker = HR_ADMIN     (POST_AUTHORITY_APPROVE): approve, reject, returnToMaker.
 *
 * <p>Two request shapes share one workflow table: CREATE configures a post as an authority for
 * a scope; DEASSIGN end-dates an existing {@link PostAuthorityConfiguration} row (never deletes
 * it). Self-approval is prohibited; only OCCUPIED posts may receive new CREATE requests; one active
 * request per (post, authorityType) (DB partial unique index is the backstop). The landed
 * table's per-scope uniqueness (at most one open-ended configuration per HO / department[+HoD
 * precedence] / regional office / DPC) is checked here before approval and backstopped by the
 * V147 partial unique indexes.
 *
 * <p>This service never resolves or stores an authority HOLDER - see {@link PostAuthorityResolver}.
 */
@Service
@Transactional(readOnly = true)
public class PostAuthorityConfigurationService {

    private static final List<PostAuthorityConfigurationRequestStatus> ACTIVE_REQUEST_STATUSES = List.of(
            PostAuthorityConfigurationRequestStatus.DRAFT,
            PostAuthorityConfigurationRequestStatus.SUBMITTED,
            PostAuthorityConfigurationRequestStatus.RETURNED);

    private final PostAuthorityConfigurationRequestRepository requestRepository;
    private final PostAuthorityConfigurationRepository configurationRepository;
    private final PostMasterRepository postMasterRepository;
    private final DepartmentRepository departmentRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;
    private final DepartmentalPurchaseCentreRepository dpcRepository;
    private final PostAuditEventRepository auditEventRepository;
    private final PostAuthorityResolver resolver;
    private final ObjectMapper objectMapper;

    public PostAuthorityConfigurationService(PostAuthorityConfigurationRequestRepository requestRepository,
                                              PostAuthorityConfigurationRepository configurationRepository,
                                              PostMasterRepository postMasterRepository,
                                              DepartmentRepository departmentRepository,
                                              RegionalOfficeRepository regionalOfficeRepository,
                                              DepartmentalPurchaseCentreRepository dpcRepository,
                                              PostAuditEventRepository auditEventRepository,
                                              PostAuthorityResolver resolver,
                                              ObjectMapper objectMapper) {
        this.requestRepository = requestRepository;
        this.configurationRepository = configurationRepository;
        this.postMasterRepository = postMasterRepository;
        this.departmentRepository = departmentRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
        this.dpcRepository = dpcRepository;
        this.auditEventRepository = auditEventRepository;
        this.resolver = resolver;
        this.objectMapper = objectMapper;
    }

    // ----------------------------------------------------------------- Maker: create draft

    @Transactional
    public PostAuthorityConfigurationRequestResponse createDraft(PostAuthorityType authorityType,
                                                                   PostAuthorityConfigurationRequestType requestType,
                                                                   Long postId,
                                                                   Long targetConfigurationId,
                                                                   String makerUsername) {
        PostMaster post = resolvePost(postId);
        PostAuthorityConfigurationRequestType type = requestType != null
                ? requestType : PostAuthorityConfigurationRequestType.CREATE;

        if (type == PostAuthorityConfigurationRequestType.CREATE) {
            requireOccupiedAuthorityPost(post);
        }

        if (requestRepository.existsByPost_IdAndAuthorityTypeAndStatusIn(post.getId(), authorityType, ACTIVE_REQUEST_STATUSES)) {
            throw new MasterDataConflictException(
                    "Post " + post.getPostCode() + " already has an active " + authorityType
                            + " authority request. Only one active request is permitted per post and authority type.");
        }

        String requestNumber = generateRequestNumber();
        PostAuthorityConfigurationRequest request =
                new PostAuthorityConfigurationRequest(requestNumber, type, authorityType, post);

        if (type == PostAuthorityConfigurationRequestType.DEASSIGN) {
            if (targetConfigurationId == null) {
                throw new MasterDataValidationException("targetConfigurationId is required for a DEASSIGN request.");
            }
            PostAuthorityConfiguration target = configurationRepository.findByIdAndDeletedAtIsNull(targetConfigurationId)
                    .orElseThrow(() -> new MasterDataNotFoundException("PostAuthorityConfiguration", targetConfigurationId));
            if (target.getEffectiveTo() != null) {
                throw new MasterDataConflictException(
                        "Configuration " + targetConfigurationId + " is already deassigned (effective to "
                                + target.getEffectiveTo() + ").");
            }
            if (!target.getPost().getId().equals(post.getId()) || target.getAuthorityType() != authorityType) {
                throw new MasterDataValidationException(
                        "targetConfigurationId " + targetConfigurationId + " does not match the given post/authorityType.");
            }
            request.setTargetConfiguration(target);
        }

        return toResponse(requestRepository.save(request));
    }

    // ----------------------------------------------------------------- Maker: submit / resubmit

    @Transactional
    public PostAuthorityConfigurationRequestResponse submit(Long requestId,
                                                              PostAuthorityConfigurationSubmitDto dto,
                                                              String makerUsername) {
        PostAuthorityConfigurationRequest request = findOrThrow(requestId);
        requireStatus(request, "submitted",
                PostAuthorityConfigurationRequestStatus.DRAFT, PostAuthorityConfigurationRequestStatus.RETURNED);

        PostMaster post = request.getPost();
        if (request.getRequestType() == PostAuthorityConfigurationRequestType.CREATE) {
            requireOccupiedAuthorityPost(post);
            if (dto.effectiveFrom() == null) {
                throw new MasterDataValidationException("effectiveFrom is required.");
            }
            applyCreateScope(request, dto);
            request.setEffectiveFrom(dto.effectiveFrom());
            request.setEffectiveTo(null);
        } else {
            if (dto.effectiveTo() == null) {
                throw new MasterDataValidationException("effectiveTo (the deassignment date) is required.");
            }
            PostAuthorityConfiguration target = request.getTargetConfiguration();
            if (target == null) {
                throw new MasterDataValidationException("This DEASSIGN request has no target configuration.");
            }
            if (!dto.effectiveTo().isAfter(target.getEffectiveFrom())) {
                throw new MasterDataValidationException(
                        "effectiveTo must be after the configuration's effectiveFrom (" + target.getEffectiveFrom() + ").");
            }
            request.setEffectiveTo(dto.effectiveTo());
        }

        request.setSourceReference(dto.sourceReference());
        request.setRemarks(dto.remarks());
        request.setSubmittedBy(makerUsername);
        request.setSubmittedAt(Instant.now());
        request.setStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);

        try {
            return toResponse(requestRepository.saveAndFlush(request));
        } catch (DataIntegrityViolationException ex) {
            throw new MasterDataConflictException(
                    "Post " + post.getPostCode() + " already has an active " + request.getAuthorityType()
                            + " authority request (concurrent submission detected).");
        }
    }

    private void applyCreateScope(PostAuthorityConfigurationRequest request, PostAuthorityConfigurationSubmitDto dto) {
        switch (request.getAuthorityType()) {
            case HEAD_OF_ORGANISATION -> {
                requireAbsent(dto.departmentId(), "departmentId", request.getAuthorityType());
                requireAbsent(dto.regionalOfficeId(), "regionalOfficeId", request.getAuthorityType());
                requireAbsent(dto.dpcId(), "dpcId", request.getAuthorityType());
                requireAbsent(dto.hodPrecedence(), "hodPrecedence", request.getAuthorityType());
                request.setDepartment(null);
                request.setRegionalOffice(null);
                request.setDpc(null);
                request.setHodPrecedence(null);
            }
            case DIRECTOR -> {
                request.setDepartment(resolveDepartment(requireField(dto.departmentId(), "departmentId", request.getAuthorityType())));
                requireAbsent(dto.regionalOfficeId(), "regionalOfficeId", request.getAuthorityType());
                requireAbsent(dto.dpcId(), "dpcId", request.getAuthorityType());
                requireAbsent(dto.hodPrecedence(), "hodPrecedence", request.getAuthorityType());
                request.setRegionalOffice(null);
                request.setDpc(null);
                request.setHodPrecedence(null);
            }
            case HOD -> {
                request.setDepartment(resolveDepartment(requireField(dto.departmentId(), "departmentId", request.getAuthorityType())));
                request.setHodPrecedence(requireField(dto.hodPrecedence(), "hodPrecedence", request.getAuthorityType()));
                requireAbsent(dto.regionalOfficeId(), "regionalOfficeId", request.getAuthorityType());
                requireAbsent(dto.dpcId(), "dpcId", request.getAuthorityType());
                request.setRegionalOffice(null);
                request.setDpc(null);
            }
            case REGIONAL_MANAGER -> {
                request.setRegionalOffice(resolveRegionalOffice(requireField(dto.regionalOfficeId(), "regionalOfficeId", request.getAuthorityType())));
                requireAbsent(dto.departmentId(), "departmentId", request.getAuthorityType());
                requireAbsent(dto.dpcId(), "dpcId", request.getAuthorityType());
                requireAbsent(dto.hodPrecedence(), "hodPrecedence", request.getAuthorityType());
                request.setDepartment(null);
                request.setDpc(null);
                request.setHodPrecedence(null);
            }
            case DPC_MANAGER -> {
                request.setDpc(resolveDpc(requireField(dto.dpcId(), "dpcId", request.getAuthorityType())));
                requireAbsent(dto.departmentId(), "departmentId", request.getAuthorityType());
                requireAbsent(dto.regionalOfficeId(), "regionalOfficeId", request.getAuthorityType());
                requireAbsent(dto.hodPrecedence(), "hodPrecedence", request.getAuthorityType());
                request.setDepartment(null);
                request.setRegionalOffice(null);
                request.setHodPrecedence(null);
            }
        }
    }

    // ----------------------------------------------------------------- Maker: withdraw

    @Transactional
    public PostAuthorityConfigurationRequestResponse withdraw(Long requestId, String makerUsername) {
        PostAuthorityConfigurationRequest request = findOrThrow(requestId);

        if (!ACTIVE_REQUEST_STATUSES.contains(request.getStatus())) {
            throw new MasterDataValidationException(
                    "Request " + request.getRequestNumber() + " cannot be withdrawn in status " + request.getStatus()
                            + ". Only DRAFT, SUBMITTED or RETURNED requests may be withdrawn.");
        }
        if (request.getSubmittedBy() != null && !request.getSubmittedBy().equals(makerUsername)) {
            throw new BusinessRuleViolationException(
                    "Only the original submitter may withdraw request " + request.getRequestNumber() + ".");
        }

        request.setStatus(PostAuthorityConfigurationRequestStatus.WITHDRAWN);
        recordAudit(request.getPost(), "AUTHORITY_REQUEST_WITHDRAWN", makerUsername, request.getRequestNumber(),
                null, null, "Authority " + request.getRequestType() + " request withdrawn by " + makerUsername);

        return toResponse(request);
    }

    // ----------------------------------------------------------------- Checker: approve

    @Transactional
    public PostAuthorityConfigurationRequestResponse approve(Long requestId,
                                                               PostAuthorityConfigurationApprovalDto dto,
                                                               String checkerUsername) {
        PostAuthorityConfigurationRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, "approved", PostAuthorityConfigurationRequestStatus.SUBMITTED);
        requireNoSelfApproval(request, checkerUsername);

        if (request.getRequestType() == PostAuthorityConfigurationRequestType.CREATE) {
            approveCreate(request, checkerUsername);
        } else {
            approveDeassign(request, checkerUsername);
        }

        request.setReviewedBy(checkerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(dto.remarks());
        request.setStatus(PostAuthorityConfigurationRequestStatus.APPROVED);

        return toResponse(request);
    }

    private void approveCreate(PostAuthorityConfigurationRequest request, String checkerUsername) {
        PostMaster post = request.getPost();
        requireOccupiedAuthorityPost(post);

        Long deptId = request.getDepartment() != null ? request.getDepartment().getId() : null;
        Long roId = request.getRegionalOffice() != null ? request.getRegionalOffice().getId() : null;
        Long dpcId = request.getDpc() != null ? request.getDpc().getId() : null;

        List<PostAuthorityConfiguration> conflicting = configurationRepository.findCurrentOpenEnded(
                request.getAuthorityType(), deptId, roId, dpcId, request.getHodPrecedence());
        if (!conflicting.isEmpty()) {
            throw new MasterDataConflictException(
                    "An effective " + request.getAuthorityType() + " configuration already exists for this scope"
                            + (request.getHodPrecedence() != null ? " and precedence " + request.getHodPrecedence() : "")
                            + " (configuration " + conflicting.get(0).getId()
                            + "). Deassign it before approving a replacement.");
        }
        if (request.getAuthorityType() == PostAuthorityType.HOD) {
            boolean postAlreadyConfiguredForDept = configurationRepository
                    .findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(post.getId(), PostAuthorityType.HOD)
                    .stream()
                    .anyMatch(c -> c.getDepartment() != null && c.getDepartment().getId().equals(deptId));
            if (postAlreadyConfiguredForDept) {
                throw new MasterDataConflictException(
                        "Post " + post.getPostCode() + " is already an effective HOD post for this department.");
            }
        }

        PostAuthorityConfiguration configuration = new PostAuthorityConfiguration(
                post, request.getAuthorityType(), request.getDepartment(), request.getRegionalOffice(), request.getDpc(),
                request.getHodPrecedence(), request.getEffectiveFrom(), request.getSourceReference(),
                request.getRemarks(), request, checkerUsername);

        try {
            configurationRepository.saveAndFlush(configuration);
        } catch (DataIntegrityViolationException ex) {
            throw new MasterDataConflictException(
                    "An effective " + request.getAuthorityType()
                            + " configuration already exists for this scope (concurrent approval detected).");
        }

        recordAudit(post, "AUTHORITY_CONFIGURATION_APPROVED", checkerUsername, request.getRequestNumber(), null,
                snapshotJson(Map.of(
                        "authorityType", request.getAuthorityType().name(),
                        "postId", post.getId(),
                        "effectiveFrom", request.getEffectiveFrom().toString())),
                "Authority configuration approved; effective " + request.getEffectiveFrom());
    }

    private void approveDeassign(PostAuthorityConfigurationRequest request, String checkerUsername) {
        PostAuthorityConfiguration target = request.getTargetConfiguration();
        if (target == null) {
            throw new MasterDataValidationException("This DEASSIGN request has no target configuration.");
        }
        if (target.getEffectiveTo() != null) {
            throw new MasterDataConflictException(
                    "Configuration " + target.getId() + " was already deassigned (effective to "
                            + target.getEffectiveTo() + ") before this request could be approved.");
        }

        target.setEffectiveTo(request.getEffectiveTo());
        target.setDeassignedByRequest(request);
        configurationRepository.save(target);

        recordAudit(request.getPost(), "AUTHORITY_CONFIGURATION_DEASSIGNED", checkerUsername, request.getRequestNumber(),
                null, snapshotJson(Map.of("configurationId", target.getId(), "effectiveTo", request.getEffectiveTo().toString())),
                "Authority configuration " + target.getId() + " deassigned effective " + request.getEffectiveTo()
                        + " (history preserved, not deleted).");
    }

    // ----------------------------------------------------------------- Checker: reject / return

    @Transactional
    public PostAuthorityConfigurationRequestResponse reject(Long requestId,
                                                              PostAuthorityConfigurationApprovalDto dto,
                                                              String checkerUsername) {
        PostAuthorityConfigurationRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, "rejected", PostAuthorityConfigurationRequestStatus.SUBMITTED);
        requireNoSelfApproval(request, checkerUsername);
        requireRemarks(dto, "Rejection");

        request.setReviewedBy(checkerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(dto.remarks());
        request.setStatus(PostAuthorityConfigurationRequestStatus.REJECTED);

        recordAudit(request.getPost(), "AUTHORITY_REQUEST_REJECTED", checkerUsername, request.getRequestNumber(),
                null, null, "Authority request rejected: " + dto.remarks());

        return toResponse(request);
    }

    @Transactional
    public PostAuthorityConfigurationRequestResponse returnToMaker(Long requestId,
                                                                     PostAuthorityConfigurationApprovalDto dto,
                                                                     String checkerUsername) {
        PostAuthorityConfigurationRequest request = findOrThrowWithVersionCheck(requestId, dto.expectedVersion());
        requireStatus(request, "returned", PostAuthorityConfigurationRequestStatus.SUBMITTED);
        requireNoSelfApproval(request, checkerUsername);
        requireRemarks(dto, "Return");

        request.setReviewedBy(checkerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(dto.remarks());
        request.setStatus(PostAuthorityConfigurationRequestStatus.RETURNED);

        recordAudit(request.getPost(), "AUTHORITY_REQUEST_RETURNED", checkerUsername, request.getRequestNumber(),
                null, null, "Authority request returned to maker: " + dto.remarks());

        return toResponse(request);
    }

    // ----------------------------------------------------------------- Reads: requests

    public PostAuthorityConfigurationRequestResponse getRequestById(Long id) {
        return toResponse(findOrThrow(id));
    }

    public Page<PostAuthorityConfigurationRequestResponse> listRequests(PostAuthorityType authorityType,
                                                                          PostAuthorityConfigurationRequestStatus status,
                                                                          Pageable pageable) {
        if (authorityType != null) {
            return requestRepository.findByAuthorityTypeOrderByCreatedAtDesc(authorityType, pageable).map(this::toResponse);
        }
        if (status != null) {
            return requestRepository.findByStatusOrderByCreatedAtDesc(status, pageable).map(this::toResponse);
        }
        return requestRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toResponse);
    }

    public Page<PostAuthorityConfigurationRequestResponse> listRequestsByPost(Long postId, Pageable pageable) {
        resolvePost(postId);
        return requestRepository.findByPost_IdOrderByCreatedAtDesc(postId, pageable).map(this::toResponse);
    }

    // ----------------------------------------------------------------- Reads: configuration register / history

    public PostAuthorityConfigurationResponse getConfigurationById(Long id) {
        PostAuthorityConfiguration configuration = configurationRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new MasterDataNotFoundException("PostAuthorityConfiguration", id));
        return withResolutionNow(configuration);
    }

    public List<PostAuthorityConfigurationResponse> getConfigurationHistory(Long postId) {
        resolvePost(postId);
        return configurationRepository.findByPost_IdOrderByEffectiveFromDesc(postId).stream()
                .map(c -> c.getEffectiveTo() == null ? withResolutionNow(c) : PostAuthorityConfigurationResponse.from(c))
                .toList();
    }

    /**
     * Current (open-ended) register, with the read-only resolution snapshot attached.
     * {@code holderEmployeeCode} is applied after resolving each row (this table is small -
     * organisation-wide authority configuration, not a transactional ledger - so re-paginating
     * in memory after that filter keeps the returned page's totals correct).
     */
    public Page<PostAuthorityConfigurationResponse> getCurrentRegister(PostAuthorityType authorityType,
                                                                         Long departmentId, Long regionalOfficeId, Long dpcId,
                                                                         Long postId, String holderEmployeeCode,
                                                                         Pageable pageable) {
        if (holderEmployeeCode == null || holderEmployeeCode.isBlank()) {
            return configurationRepository
                    .findCurrentRegister(authorityType, departmentId, regionalOfficeId, dpcId, postId, pageable)
                    .map(this::withResolutionNow);
        }

        String needle = holderEmployeeCode.trim();
        List<PostAuthorityConfigurationResponse> filtered = configurationRepository
                .findCurrentRegister(authorityType, departmentId, regionalOfficeId, dpcId, postId, Pageable.unpaged())
                .map(this::withResolutionNow)
                .stream()
                .filter(r -> needle.equalsIgnoreCase(r.resolutionHolderEmployeeCode()))
                .toList();

        int start = Math.min((int) pageable.getOffset(), filtered.size());
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        return new PageImpl<>(filtered.subList(start, end), pageable, filtered.size());
    }

    // ----------------------------------------------------------------- Resolution preview (non-mutating)

    public PostAuthorityResolutionResponse previewResolution(PostAuthorityType authorityType, Long departmentId,
                                                               Long regionalOfficeId, Long dpcId, LocalDate asOf) {
        LocalDate date = asOf != null ? asOf : LocalDate.now();
        PostAuthorityResolver.ScopeKey scope = switch (authorityType) {
            case HEAD_OF_ORGANISATION -> PostAuthorityResolver.ScopeKey.NONE;
            case DIRECTOR, HOD -> PostAuthorityResolver.ScopeKey.department(departmentId);
            case REGIONAL_MANAGER -> PostAuthorityResolver.ScopeKey.regionalOffice(regionalOfficeId);
            case DPC_MANAGER -> PostAuthorityResolver.ScopeKey.dpc(dpcId);
        };
        return PostAuthorityResolutionResponse.from(resolver.resolve(authorityType, scope, date));
    }

    // ----------------------------------------------------------------- Metrics (for dashboard panel)

    public long countPendingRequests() {
        return requestRepository.countByStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);
    }

    // ----------------------------------------------------------------- Private helpers

    private PostAuthorityConfigurationResponse withResolutionNow(PostAuthorityConfiguration configuration) {
        PostAuthorityResolver.ScopeKey scope = switch (configuration.getAuthorityType()) {
            case HEAD_OF_ORGANISATION -> PostAuthorityResolver.ScopeKey.NONE;
            case DIRECTOR, HOD -> PostAuthorityResolver.ScopeKey.department(configuration.getDepartment().getId());
            case REGIONAL_MANAGER -> PostAuthorityResolver.ScopeKey.regionalOffice(configuration.getRegionalOffice().getId());
            case DPC_MANAGER -> PostAuthorityResolver.ScopeKey.dpc(configuration.getDpc().getId());
        };
        PostAuthorityResolver.Resolution resolution = resolver.resolve(configuration.getAuthorityType(), scope, LocalDate.now());
        return PostAuthorityConfigurationResponse.withResolution(configuration, resolution);
    }

    private PostAuthorityConfigurationRequestResponse toResponse(PostAuthorityConfigurationRequest r) {
        return PostAuthorityConfigurationRequestResponse.from(r);
    }

    private PostAuthorityConfigurationRequest findOrThrow(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("PostAuthorityConfigurationRequest", id));
    }

    private PostAuthorityConfigurationRequest findOrThrowWithVersionCheck(Long id, Long expectedVersion) {
        PostAuthorityConfigurationRequest r = requestRepository.findByIdWithLock(id)
                .orElseThrow(() -> new MasterDataNotFoundException("PostAuthorityConfigurationRequest", id));
        if (expectedVersion != null && !expectedVersion.equals(r.getVersion())) {
            throw new ConcurrencyConflictException(
                    "Request " + r.getRequestNumber() + " has been modified concurrently (expected version "
                            + expectedVersion + ", found " + r.getVersion() + ").");
        }
        return r;
    }

    private PostMaster resolvePost(Long id) {
        return postMasterRepository.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Post", id));
    }

    private Department resolveDepartment(Long id) {
        return departmentRepository.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Department", id));
    }

    private RegionalOffice resolveRegionalOffice(Long id) {
        return regionalOfficeRepository.findById(id).orElseThrow(() -> new MasterDataNotFoundException("RegionalOffice", id));
    }

    private DepartmentalPurchaseCentre resolveDpc(Long id) {
        return dpcRepository.findById(id).orElseThrow(() -> new MasterDataNotFoundException("DepartmentalPurchaseCentre", id));
    }

    private <T> T requireField(T value, String fieldName, PostAuthorityType type) {
        if (value == null) {
            throw new MasterDataValidationException(fieldName + " is required for " + type + ".");
        }
        return value;
    }

    private void requireAbsent(Object value, String fieldName, PostAuthorityType type) {
        if (value != null) {
            throw new MasterDataValidationException(fieldName + " must not be set for " + type + ".");
        }
    }

    private void requireStatus(PostAuthorityConfigurationRequest r, String action,
                                PostAuthorityConfigurationRequestStatus... expected) {
        for (PostAuthorityConfigurationRequestStatus s : expected) {
            if (r.getStatus() == s) return;
        }
        throw new MasterDataValidationException(
                "Request " + r.getRequestNumber() + " cannot be " + action + " (current status: " + r.getStatus() + ").");
    }

    private void requireNoSelfApproval(PostAuthorityConfigurationRequest r, String checker) {
        if (r.getSubmittedBy() != null && r.getSubmittedBy().equals(checker)) {
            throw new BusinessRuleViolationException(
                    "Self-approval is not permitted: request " + r.getRequestNumber() + " was submitted by the same user.");
        }
    }

    private void requireRemarks(PostAuthorityConfigurationApprovalDto dto, String action) {
        if (dto.remarks() == null || dto.remarks().isBlank()) {
            throw new MasterDataValidationException(action + " requires remarks explaining the decision.");
        }
    }

    /**
     * Authority is attached to a post, while its holder is derived from incumbency.  The same
     * employee may therefore hold authority for any number of occupied posts (for example, via
     * substantive, acting, or additional-charge incumbencies); this check deliberately imposes
     * no employee-level exclusivity.
     */
    private void requireOccupiedAuthorityPost(PostMaster post) {
        if (post.getVacancyStatus() != VacancyStatus.OCCUPIED) {
            throw new BusinessRuleViolationException(
                    "Post " + post.getPostCode() + " is " + post.getVacancyStatus()
                            + " and cannot be configured as an authority post. Only an OCCUPIED post may hold authority.");
        }
    }

    private String generateRequestNumber() {
        String prefix = "CR-AUTHORITY-" + Year.now().getValue() + "-";
        long seq = requestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }

    private void recordAudit(PostMaster post, String eventType, String actor, String requestRef,
                              String before, String after, String remarks) {
        auditEventRepository.save(new PostAuditEvent(post, eventType, actor, requestRef, before, after, remarks));
    }

    private String snapshotJson(Map<String, ?> data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize authority configuration snapshot", e);
        }
    }
}
