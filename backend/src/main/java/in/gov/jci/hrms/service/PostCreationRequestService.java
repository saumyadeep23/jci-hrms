package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostCreationRequestDto;
import in.gov.jci.hrms.dto.PostCreationRequestResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.PostAuditEvent;
import in.gov.jci.hrms.entity.PostCodeHistory;
import in.gov.jci.hrms.entity.PostCodeSequenceCounter;
import in.gov.jci.hrms.entity.PostCreationRequest;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostMasterVersion;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostCodeHistoryRepository;
import in.gov.jci.hrms.repository.PostCodeSequenceCounterRepository;
import in.gov.jci.hrms.repository.PostCreationRequestRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMasterVersionRepository;
import in.gov.jci.hrms.entity.PostScaleGroupAssignment;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Set;

/**
 * POST-02 maker-checker workflow for post creation and identity changes.
 *
 * <p>Maker (HR_ADMIN_PERS) submits a request; a temporary request_number is
 * assigned immediately.  No post_number or business_post_code is consumed
 * until the checker (HR_ADMIN) approves.  Self-approval is rejected by
 * comparing JWT subjects.
 *
 * <p>The approval transaction atomically:
 * <ol>
 *   <li>Allocates the next post_number from post_number_seq (CREATE_POST only).</li>
 *   <li>Generates business_post_code via a pessimistically-locked per-prefix counter.</li>
 *   <li>Creates/updates the PostMaster row.</li>
 *   <li>Closes any prior current BUSINESS code in post_code_history and inserts the new row.</li>
 *   <li>Closes the prior version in post_master_version and inserts the new row.</li>
 *   <li>Appends a post_audit_event row.</li>
 * </ol>
 */
@Service
@Transactional(readOnly = true)
public class PostCreationRequestService {

    private static final String HEAD_OFFICE_UNIT = "HO";
    private static final Set<String> UNMAPPED_REASON_CODES = Set.of(
            "LEGACY_PENDING", "TEMPORARY_UNALLOCATED", "EXEMPT_CADRE");

    private final PostCreationRequestRepository requestRepository;
    private final PostMasterRepository postMasterRepository;
    private final PostCodeHistoryRepository codeHistoryRepository;
    private final PostMasterVersionRepository versionRepository;
    private final PostAuditEventRepository auditEventRepository;
    private final PostCodeSequenceCounterRepository counterRepository;
    private final DepartmentRepository departmentRepository;
    private final DesignationRepository designationRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;
    private final DepartmentalPurchaseCentreRepository dpcRepository;
    private final GradeScaleMasterRepository gradeScaleRepository;
    private final PostHierarchyLinkValidator hierarchyLinkValidator;
    private final PostScaleGroupAssignmentRepository groupAssignmentRepository;
    private final SanctionedScaleGroupRepository sanctionedScaleGroupRepository;
    private final ObjectMapper objectMapper;

    @PersistenceContext
    private EntityManager entityManager;

    public PostCreationRequestService(PostCreationRequestRepository requestRepository,
                                       PostMasterRepository postMasterRepository,
                                       PostCodeHistoryRepository codeHistoryRepository,
                                       PostMasterVersionRepository versionRepository,
                                       PostAuditEventRepository auditEventRepository,
                                       PostCodeSequenceCounterRepository counterRepository,
                                       DepartmentRepository departmentRepository,
                                       DesignationRepository designationRepository,
                                       RegionalOfficeRepository regionalOfficeRepository,
                                       DepartmentalPurchaseCentreRepository dpcRepository,
                                       GradeScaleMasterRepository gradeScaleRepository,
                                       PostHierarchyLinkValidator hierarchyLinkValidator,
                                       PostScaleGroupAssignmentRepository groupAssignmentRepository,
                                       SanctionedScaleGroupRepository sanctionedScaleGroupRepository,
                                       ObjectMapper objectMapper) {
        this.requestRepository = requestRepository;
        this.postMasterRepository = postMasterRepository;
        this.codeHistoryRepository = codeHistoryRepository;
        this.versionRepository = versionRepository;
        this.auditEventRepository = auditEventRepository;
        this.counterRepository = counterRepository;
        this.departmentRepository = departmentRepository;
        this.designationRepository = designationRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
        this.dpcRepository = dpcRepository;
        this.gradeScaleRepository = gradeScaleRepository;
        this.hierarchyLinkValidator = hierarchyLinkValidator;
        this.groupAssignmentRepository = groupAssignmentRepository;
        this.sanctionedScaleGroupRepository = sanctionedScaleGroupRepository;
        this.objectMapper = objectMapper;
    }

    // Spring's @Autowired injection calls this constructor; the bean is provided by component scan.


    // ---------------------------------------------------------------- Maker

    /**
     * HR_ADMIN_PERS submits a post creation or identity-change request.
     * A temporary request number is allocated immediately.  No permanent
     * post_number or business_post_code is touched.
     */
    @Transactional
    public PostCreationRequestResponse submit(PostCreationRequestDto dto, String submitterUsername) {
        validateRequestType(dto);
        Department dept = resolveDepartment(dto.proposedDepartmentId());
        Designation desig = resolveDesignation(dto.proposedDesignationId());
        RegionalOffice ro = resolveRo(dto.proposedRoId());
        DepartmentalPurchaseCentre dpc = resolveDpc(dto.proposedDpcId());
        validateGradeSegment(dto.proposedGradeSegment());

        PostMaster targetPost = null;
        if (dto.requestType() == PostCreationRequestType.IDENTITY_CHANGE) {
            targetPost = resolvePost(dto.targetPostId());
            if (requestRepository.existsByTargetPost_IdAndStatusIn(
                    targetPost.getId(), List.of(PostCreationRequestStatus.PENDING_APPROVAL))) {
                throw new MasterDataConflictException(
                        "A pending identity-change request already exists for post "
                                + targetPost.getPostCode() + ". Resolve it before raising another.");
            }
        }

        PostMaster operationalPost = dto.proposedOperationalReportingPostId() != null
                ? resolvePost(dto.proposedOperationalReportingPostId()) : null;
        PostMaster administrativePost = dto.proposedAdministrativeReportingPostId() != null
                ? resolvePost(dto.proposedAdministrativeReportingPostId()) : null;
        PostMaster acceptingPost = dto.proposedAcceptingAuthorityPostId() != null
                ? resolvePost(dto.proposedAcceptingAuthorityPostId()) : null;

        hierarchyLinkValidator.validate(dto.requestType(), targetPost,
                operationalPost, administrativePost, acceptingPost);

        var group = resolveAndValidateGroupAssignment(dto, dept, desig, ro, dpc);

        String unitSegment = ro != null ? ro.getCode() : HEAD_OFFICE_UNIT;
        String requestNumber = generateRequestNumber();

        PostCreationRequest request = new PostCreationRequest(
                requestNumber, dto.requestType(), targetPost, dto.proposedTitle(),
                dept, desig, ro, dpc, unitSegment, dto.proposedGradeSegment(),
                Boolean.TRUE.equals(dto.proposedBudgeted()), dto.effectiveFrom(),
                dto.orderReference(), dto.reason(), submitterUsername);
        request.setProposedOperationalReportingPost(operationalPost);
        request.setProposedAdministrativeReportingPost(administrativePost);
        request.setProposedAcceptingAuthorityPost(acceptingPost);
        request.setProposedSanctionedGroup(group);
        request.setUnmappedReasonCode(dto.unmappedReasonCode());
        request.setUnmappedJustification(dto.unmappedJustification());

        return PostCreationRequestResponse.from(requestRepository.save(request));
    }

    // ---------------------------------------------------------------- Checker

    public Page<PostCreationRequestResponse> search(PostCreationRequestStatus status,
                                                     PostCreationRequestType requestType,
                                                     String submittedBy,
                                                     String requestNumber,
                                                     Pageable pageable) {
        return requestRepository.search(status, requestType, submittedBy, requestNumber, pageable)
                .map(PostCreationRequestResponse::from);
    }

    public PostCreationRequestResponse getById(Long id) {
        return PostCreationRequestResponse.from(findOrThrow(id));
    }

    /**
     * HR_ADMIN approves the request.  Self-approval (same JWT subject as
     * submitter) is rejected.  The full approval side-effects run in this
     * transaction; nothing commits if any step fails.
     */
    @Transactional
    public PostCreationRequestResponse approve(Long requestId, Long expectedVersion,
                                                String remarks, String approverUsername) {
        PostCreationRequest request = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(request, PostCreationRequestStatus.PENDING_APPROVAL, "approved");

        if (request.getSubmittedBy().equals(approverUsername)) {
            throw new BusinessRuleViolationException(
                    "Self-approval is not permitted: request " + request.getRequestNumber()
                            + " was submitted by the same user.");
        }

        if (request.getRequestType() == PostCreationRequestType.CREATE_POST) {
            approveCreatePost(request, approverUsername);
        } else {
            approveIdentityChange(request, approverUsername);
        }

        request.setStatus(PostCreationRequestStatus.APPROVED);
        request.setReviewedBy(approverUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        return PostCreationRequestResponse.from(request);
    }

    /** HR_ADMIN rejects without allocating any identifier. */
    @Transactional
    public PostCreationRequestResponse reject(Long requestId, Long expectedVersion,
                                               String remarks, String approverUsername) {
        PostCreationRequest request = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(request, PostCreationRequestStatus.PENDING_APPROVAL, "rejected");

        if (request.getSubmittedBy().equals(approverUsername)) {
            throw new BusinessRuleViolationException(
                    "Self-rejection is not permitted for request " + request.getRequestNumber() + ".");
        }

        request.setStatus(PostCreationRequestStatus.REJECTED);
        request.setReviewedBy(approverUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        return PostCreationRequestResponse.from(request);
    }

    /** HR_ADMIN_PERS withdraws their own pending request. */
    @Transactional
    public PostCreationRequestResponse withdraw(Long requestId, String submitterUsername) {
        PostCreationRequest request = findOrThrow(requestId);
        if (!request.getSubmittedBy().equals(submitterUsername)) {
            throw new BusinessRuleViolationException(
                    "Only the original submitter may withdraw request " + request.getRequestNumber() + ".");
        }
        requireStatus(request, PostCreationRequestStatus.PENDING_APPROVAL, "withdrawn");
        request.setStatus(PostCreationRequestStatus.WITHDRAWN);
        return PostCreationRequestResponse.from(request);
    }

    // ---------------------------------------------------------------- Identifier lookups

    public PostCreationRequestResponse getByRequestNumber(String requestNumber) {
        return PostCreationRequestResponse.from(
                requestRepository.findByRequestNumber(requestNumber)
                        .orElseThrow(() -> new MasterDataNotFoundException("PostCreationRequest", 0L)));
    }

    // ---------------------------------------------------------------- Private: approval logic

    private void approveCreatePost(PostCreationRequest request, String approver) {
        String postNumber = allocatePostNumber();
        String unitSeg = request.getProposedUnitSegment();
        String deptCode = request.getProposedDepartment().getCode();
        String gradeSeg = request.getProposedGradeSegment();
        String businessCode = allocateBusinessPostCode(unitSeg, deptCode, gradeSeg);

        assertCodeNotPreviouslyUsed(businessCode);

        hierarchyLinkValidator.validateAtApproval(null,
                request.getProposedOperationalReportingPost(),
                request.getProposedAdministrativeReportingPost(),
                request.getProposedAcceptingAuthorityPost());

        PostMaster post = new PostMaster(
                businessCode,
                request.getProposedTitle(),
                request.getProposedDepartment(),
                request.getProposedDesignation(),
                true);
        post.setPostNumber(postNumber);
        post.setBusinessPostCode(businessCode);
        post.setRegionalOffice(request.getProposedRegionalOffice());
        post.setDepartmentalPurchaseCentre(request.getProposedDpc());
        post.setBudgeted(request.isProposedBudgeted());
        post.setUnitSegment(unitSeg);
        post.setGradeSegment(gradeSeg);
        post.setOperationalReportingPost(request.getProposedOperationalReportingPost());
        post.setAdministrativeReportingPost(request.getProposedAdministrativeReportingPost());
        post.setAcceptingAuthorityPost(request.getProposedAcceptingAuthorityPost());
        post.setEffectiveStartDate(request.getEffectiveFrom() != null
                ? request.getEffectiveFrom() : LocalDate.now());
        post = postMasterRepository.saveAndFlush(post);

        createGroupAssignmentIfRequested(post, request, approver);

        LocalDate effectiveFrom = request.getEffectiveFrom() != null
                ? request.getEffectiveFrom() : LocalDate.now();

        codeHistoryRepository.save(
                new PostCodeHistory(post, "BUSINESS", businessCode, effectiveFrom, true));

        int nextVersion = versionRepository.findMaxVersionNumber(post.getId()) + 1;
        versionRepository.save(new PostMasterVersion(
                post, nextVersion, effectiveFrom,
                snapshotJson(post), approver, request.getRequestNumber()));

        auditEventRepository.save(new PostAuditEvent(
                post, "CREATE_POST_APPROVED", approver,
                request.getRequestNumber(), null, snapshotJson(post),
                "Post created with post_number=" + postNumber + ", business_post_code=" + businessCode));
    }

    private void approveIdentityChange(PostCreationRequest request, String approver) {
        PostMaster post = resolvePost(request.getTargetPost().getId());

        hierarchyLinkValidator.validateAtApproval(post.getId(),
                request.getProposedOperationalReportingPost(),
                request.getProposedAdministrativeReportingPost(),
                request.getProposedAcceptingAuthorityPost());

        String beforeState = snapshotJson(post);

        String unitSeg = request.getProposedUnitSegment();
        String deptCode = request.getProposedDepartment().getCode();
        String gradeSeg = request.getProposedGradeSegment();

        String oldBusinessCode = post.getBusinessPostCode();
        boolean codeChanges = !unitSeg.equals(post.getUnitSegment())
                || !deptCode.equals(post.getDepartment().getCode())
                || !gradeSeg.equals(post.getGradeSegment());

        String newBusinessCode;
        if (codeChanges) {
            newBusinessCode = allocateBusinessPostCode(unitSeg, deptCode, gradeSeg);
            assertCodeNotPreviouslyUsed(newBusinessCode);
        } else {
            newBusinessCode = oldBusinessCode;
        }

        LocalDate effectiveFrom = request.getEffectiveFrom() != null
                ? request.getEffectiveFrom() : LocalDate.now();

        // Update post attributes (post_number never changes)
        post.setTitle(request.getProposedTitle());
        post.setDepartment(request.getProposedDepartment());
        post.setDesignation(request.getProposedDesignation());
        post.setRegionalOffice(request.getProposedRegionalOffice());
        post.setDepartmentalPurchaseCentre(request.getProposedDpc());
        post.setBudgeted(request.isProposedBudgeted());
        post.setUnitSegment(unitSeg);
        post.setGradeSegment(gradeSeg);
        post.setOperationalReportingPost(request.getProposedOperationalReportingPost());
        post.setAdministrativeReportingPost(request.getProposedAdministrativeReportingPost());
        post.setAcceptingAuthorityPost(request.getProposedAcceptingAuthorityPost());

        if (codeChanges) {
            post.setBusinessPostCode(newBusinessCode);
            codeHistoryRepository.closeCurrentBusinessCode(post.getId(), effectiveFrom.minusDays(1));
            codeHistoryRepository.save(
                    new PostCodeHistory(post, "BUSINESS", newBusinessCode, effectiveFrom, true));
        }

        postMasterRepository.saveAndFlush(post);

        createGroupAssignmentIfRequested(post, request, approver);

        // Close prior version, create new
        versionRepository.findByPost_IdAndEffectiveToIsNull(post.getId())
                .ifPresent(v -> v.setEffectiveTo(effectiveFrom.minusDays(1)));

        int nextVersion = versionRepository.findMaxVersionNumber(post.getId()) + 1;
        versionRepository.save(new PostMasterVersion(
                post, nextVersion, effectiveFrom,
                snapshotJson(post), approver, request.getRequestNumber()));

        auditEventRepository.save(new PostAuditEvent(
                post, "IDENTITY_CHANGE_APPROVED", approver,
                request.getRequestNumber(), beforeState, snapshotJson(post),
                codeChanges
                        ? "Business code changed from " + oldBusinessCode + " to " + newBusinessCode
                        : "Attributes updated; business code unchanged"));
    }

    // ---------------------------------------------------------------- Private: allocation helpers

    private String allocatePostNumber() {
        Number seq = (Number) entityManager
                .createNativeQuery("SELECT nextval('post_number_seq')")
                .getSingleResult();
        return Long.toString(seq.longValue());
    }

    /**
     * Locks (SELECT FOR UPDATE) the counter row for the given prefix, creates
     * it if absent, increments and returns the formatted business_post_code.
     * The lock prevents concurrent approvals from generating the same code.
     */
    private String allocateBusinessPostCode(String unitSeg, String deptCode, String gradeSeg) {
        String prefixKey = unitSeg + "-" + deptCode + "-" + gradeSeg;
        PostCodeSequenceCounter counter = counterRepository
                .findByPrefixKeyForUpdate(prefixKey)
                .orElseGet(() -> counterRepository.saveAndFlush(new PostCodeSequenceCounter(prefixKey)));
        int seq = counter.nextValue();
        counterRepository.save(counter);
        return prefixKey + "-" + String.format("%04d", seq);
    }

    private void assertCodeNotPreviouslyUsed(String code) {
        if (codeHistoryRepository.existsByCodeValueAndCodeType(code, "BUSINESS")) {
            throw new MasterDataConflictException(
                    "Business post code '" + code + "' has been used before and cannot be reissued.");
        }
    }

    // ---------------------------------------------------------------- Private: helpers

    private PostCreationRequest findOrThrow(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("PostCreationRequest", id));
    }

    private PostCreationRequest findOrThrowWithVersionCheck(Long id, Long expectedVersion) {
        PostCreationRequest r = findOrThrow(id);
        if (expectedVersion != null && !expectedVersion.equals(r.getVersion())) {
            throw new ConcurrencyConflictException(
                    "Request " + r.getRequestNumber() + " has been modified concurrently "
                            + "(expected version " + expectedVersion + ", found " + r.getVersion() + ").");
        }
        return r;
    }

    private void requireStatus(PostCreationRequest r, PostCreationRequestStatus expected, String action) {
        if (r.getStatus() != expected) {
            throw new MasterDataValidationException(
                    "Request " + r.getRequestNumber() + " cannot be " + action
                            + " (current status: " + r.getStatus() + ").");
        }
    }

    private void validateRequestType(PostCreationRequestDto dto) {
        if (dto.requestType() == PostCreationRequestType.IDENTITY_CHANGE && dto.targetPostId() == null) {
            throw new MasterDataValidationException("targetPostId is required for IDENTITY_CHANGE requests.");
        }
        if (dto.requestType() == PostCreationRequestType.CREATE_POST && dto.targetPostId() != null) {
            throw new MasterDataValidationException("targetPostId must be null for CREATE_POST requests.");
        }
    }

    private in.gov.jci.hrms.entity.SanctionedScaleGroup resolveAndValidateGroupAssignment(
            PostCreationRequestDto dto, Department dept, Designation designation,
            RegionalOffice ro, DepartmentalPurchaseCentre dpc) {
        boolean hasGroup = dto.proposedSanctionedGroupId() != null;
        boolean hasReason = dto.unmappedReasonCode() != null && !dto.unmappedReasonCode().isBlank()
                && dto.unmappedJustification() != null && !dto.unmappedJustification().isBlank();
        if (hasGroup == hasReason) {
            throw new MasterDataValidationException(
                    "A post request must contain exactly one of a sanctioned group or an unmapped reason and justification.");
        }
        if (!hasGroup) {
            if (!UNMAPPED_REASON_CODES.contains(dto.unmappedReasonCode())) {
                throw new MasterDataValidationException("Unsupported unmapped reason code.");
            }
            return null;
        }

        var group = sanctionedScaleGroupRepository.findById(dto.proposedSanctionedGroupId())
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroup", dto.proposedSanctionedGroupId()));
        if (group.getStatus() != in.gov.jci.hrms.entity.SanctionedGroupStatus.ACTIVE) {
            throw new MasterDataValidationException("The selected sanctioned group is not active.");
        }
        if ((group.getDepartment() != null && !group.getDepartment().getId().equals(dept.getId()))
                || (group.getRegionalOffice() != null && (ro == null || !group.getRegionalOffice().getId().equals(ro.getId())))
                || (group.getDpc() != null && (dpc == null || !group.getDpc().getId().equals(dpc.getId())))) {
            throw new MasterDataValidationException("The selected sanctioned group does not match the post's organisational scope.");
        }
        boolean allowed = group.getAllowedCombinations().stream().anyMatch(c ->
                c.getDesignation().getId().equals(designation.getId())
                        && c.getGradeScale().getScaleCode().equals(dto.proposedGradeSegment()));
        if (!allowed) {
            throw new MasterDataValidationException("The proposed designation and grade scale are not permitted by the selected sanctioned group.");
        }
        return group;
    }

    private void createGroupAssignmentIfRequested(PostMaster post, PostCreationRequest request, String approver) {
        if (request.getProposedSanctionedGroup() == null) return;
        LocalDate effective = request.getEffectiveFrom() != null ? request.getEffectiveFrom() : LocalDate.now();
        var previous = groupAssignmentRepository.findEffectiveForPost(post.getId(), effective);
        if (previous.isPresent() && previous.get().getGroup().getId()
                .equals(request.getProposedSanctionedGroup().getId())) {
            return; // identity-only change; preserve the existing immutable assignment interval.
        }
        previous.ifPresent(value -> value.setEffectiveEndDate(effective.minusDays(1)));
        var assignment = new PostScaleGroupAssignment(
                post, request.getProposedSanctionedGroup(), effective, approver, request);
        groupAssignmentRepository.findFirstByPost_IdAndEffectiveDateGreaterThanOrderByEffectiveDateAsc(post.getId(), effective)
                .ifPresent(next -> assignment.setEffectiveEndDate(next.getEffectiveDate().minusDays(1)));
        groupAssignmentRepository.save(assignment);
    }

    private void validateGradeSegment(String gradeSegment) {
        gradeScaleRepository.findByScaleCode(gradeSegment)
                .orElseThrow(() -> new MasterDataNotFoundException("GradeScale with code", gradeSegment));
    }

    private PostMaster resolvePost(Long id) {
        if (id == null) throw new MasterDataValidationException("targetPostId is required.");
        return postMasterRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Post", id));
    }

    private Department resolveDepartment(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Department", id));
    }

    private Designation resolveDesignation(Long id) {
        return designationRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Designation", id));
    }

    private RegionalOffice resolveRo(Long id) {
        if (id == null) return null;
        return regionalOfficeRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Regional Office", id));
    }

    private DepartmentalPurchaseCentre resolveDpc(Long id) {
        if (id == null) return null;
        return dpcRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("DPC", id));
    }

    private String generateRequestNumber() {
        String prefix = "PCRQ-" + Year.now().getValue() + "-";
        long seq = requestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }

    private String snapshotJson(PostMaster post) {
        try {
            java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", post.getId() != null ? post.getId() : 0);
            m.put("postCode", post.getPostCode());
            m.put("postNumber", post.getPostNumber() != null ? post.getPostNumber() : "");
            m.put("businessPostCode", post.getBusinessPostCode() != null ? post.getBusinessPostCode() : "");
            m.put("title", post.getTitle());
            m.put("departmentId", post.getDepartment().getId());
            m.put("designationId", post.getDesignation().getId());
            m.put("unitSegment", post.getUnitSegment() != null ? post.getUnitSegment() : "");
            m.put("gradeSegment", post.getGradeSegment() != null ? post.getGradeSegment() : "");
            m.put("operationalReportingPostId", post.getOperationalReportingPost() != null ? post.getOperationalReportingPost().getId() : null);
            m.put("administrativeReportingPostId", post.getAdministrativeReportingPost() != null ? post.getAdministrativeReportingPost().getId() : null);
            m.put("acceptingAuthorityPostId", post.getAcceptingAuthorityPost() != null ? post.getAcceptingAuthorityPost().getId() : null);
            return objectMapper.writeValueAsString(m);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize PostMaster snapshot", e);
        }
    }
}
