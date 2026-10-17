package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.RpApprovalDto;
import in.gov.jci.hrms.dto.RpPromotionPathPreviewResponse;
import in.gov.jci.hrms.dto.RpRuleSetRequestDto;
import in.gov.jci.hrms.dto.RpRuleSetRequestResponse;
import in.gov.jci.hrms.dto.RpRuleSetResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.RpAuditEvent;
import in.gov.jci.hrms.entity.RpPromotionMode;
import in.gov.jci.hrms.entity.RpPromotionRuleSet;
import in.gov.jci.hrms.entity.RpRuleSetRequest;
import in.gov.jci.hrms.entity.RpRuleSetRequestStatus;
import in.gov.jci.hrms.entity.RpRuleSetRequestType;
import in.gov.jci.hrms.entity.RpRuleSetStatus;
import in.gov.jci.hrms.entity.SanctionedScaleGroup;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.RpAuditEventRepository;
import in.gov.jci.hrms.repository.RpPromotionRuleSetRepository;
import in.gov.jci.hrms.repository.RpRuleSetRequestRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupAsOfRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class RpRuleSetService {

    private static final AtomicLong SEQUENCE = new AtomicLong(1);

    private final RpPromotionRuleSetRepository ruleSetRepository;
    private final RpRuleSetRequestRepository requestRepository;
    private final RpAuditEventRepository auditRepository;
    private final SanctionedScaleGroupRepository groupRepository;
    private final GradeScaleMasterRepository gradeScaleRepository;
    private final DepartmentRepository departmentRepository;
    private final RegionalOfficeRepository roRepository;
    private final DepartmentalPurchaseCentreRepository dpcRepository;
    private final PostScaleGroupAssignmentRepository assignmentRepository;
    private final SanctionedScaleGroupAsOfRepository asOfRepository;

    public RpRuleSetService(RpPromotionRuleSetRepository ruleSetRepository,
                             RpRuleSetRequestRepository requestRepository,
                             RpAuditEventRepository auditRepository,
                             SanctionedScaleGroupRepository groupRepository,
                             GradeScaleMasterRepository gradeScaleRepository,
                             DepartmentRepository departmentRepository,
                             RegionalOfficeRepository roRepository,
                             DepartmentalPurchaseCentreRepository dpcRepository,
                             PostScaleGroupAssignmentRepository assignmentRepository,
                             SanctionedScaleGroupAsOfRepository asOfRepository) {
        this.ruleSetRepository = ruleSetRepository;
        this.requestRepository = requestRepository;
        this.auditRepository = auditRepository;
        this.groupRepository = groupRepository;
        this.gradeScaleRepository = gradeScaleRepository;
        this.departmentRepository = departmentRepository;
        this.roRepository = roRepository;
        this.dpcRepository = dpcRepository;
        this.assignmentRepository = assignmentRepository;
        this.asOfRepository = asOfRepository;
    }

    // ---------------------------------------------------------------- Queries

    public Page<RpRuleSetResponse> searchRuleSets(RpRuleSetStatus status, Pageable pageable) {
        return ruleSetRepository.search(status, pageable).map(RpRuleSetResponse::from);
    }

    public RpRuleSetResponse getRuleSetById(Long id) {
        return RpRuleSetResponse.from(findRuleSetOrThrow(id));
    }

    public Page<RpRuleSetRequestResponse> searchRequests(
            RpRuleSetRequestStatus status, RpRuleSetRequestType requestType,
            String submittedBy, Pageable pageable) {
        return requestRepository.search(status, requestType, submittedBy, pageable)
                .map(RpRuleSetRequestResponse::from);
    }

    public RpRuleSetRequestResponse getRequestById(Long id) {
        return RpRuleSetRequestResponse.from(findRequestOrThrow(id));
    }

    // ---------------------------------------------------------------- Maker: submit

    @Transactional
    public RpRuleSetRequestResponse submit(RpRuleSetRequestDto dto, String submitterUsername) {
        if (dto.requestType() == null) {
            throw new MasterDataValidationException("requestType is required");
        }

        RpPromotionRuleSet targetRuleSet = null;
        if (dto.requestType() != RpRuleSetRequestType.CREATE_RULE) {
            if (dto.targetRuleSetId() == null) {
                throw new MasterDataValidationException("targetRuleSetId is required for " + dto.requestType());
            }
            targetRuleSet = findRuleSetOrThrow(dto.targetRuleSetId());
            if (requestRepository.existsByTargetRuleSet_IdAndStatus(
                    targetRuleSet.getId(), RpRuleSetRequestStatus.SUBMITTED)) {
                throw new MasterDataConflictException(
                        "A pending request already exists for rule set " + targetRuleSet.getRuleSetCode()
                                + ". Resolve it before raising another.");
            }
        }

        String requestNumber = generateRequestNumber();
        RpRuleSetRequest request = new RpRuleSetRequest(requestNumber, dto.requestType(), targetRuleSet);

        switch (dto.requestType()) {
            case CREATE_RULE -> populateCreateFields(request, dto);
            case AMEND_RULE  -> populateAmendFields(request, dto);
            case ACTIVATE_RULE, DEACTIVATE_RULE -> { /* no proposed fields needed */ }
        }

        request.setSubmittedBy(submitterUsername);
        request.setSubmittedAt(Instant.now());

        return RpRuleSetRequestResponse.from(requestRepository.save(request));
    }

    private void populateCreateFields(RpRuleSetRequest request, RpRuleSetRequestDto dto) {
        requireField(dto.proposedRuleSetCode(), "proposedRuleSetCode");
        requireField(dto.proposedTitle(), "proposedTitle");
        requireNotNull(dto.proposedCadre(), "proposedCadre");
        requireNotNull(dto.proposedFeederGroupId(), "proposedFeederGroupId");
        requireNotNull(dto.proposedTargetGroupId(), "proposedTargetGroupId");
        requireNotNull(dto.proposedPromotionMode(), "proposedPromotionMode");
        requireNotNull(dto.proposedEffectiveFrom(), "proposedEffectiveFrom");
        requireField(dto.proposedSourceReference(), "proposedSourceReference");

        if (ruleSetRepository.existsByRuleSetCode(dto.proposedRuleSetCode())) {
            throw new MasterDataConflictException(
                    "Rule set code '" + dto.proposedRuleSetCode() + "' is already in use.");
        }

        SanctionedScaleGroup feederGroup = findGroupOrThrow(dto.proposedFeederGroupId());
        SanctionedScaleGroup targetGroup = findGroupOrThrow(dto.proposedTargetGroupId());

        validateInSituGroupMatch(dto.proposedPromotionMode(), feederGroup, targetGroup);
        validateSameCadre(feederGroup, targetGroup);
        validateScopeExclusivity(dto.proposedDepartmentId(), dto.proposedRoId(), dto.proposedDpcId());

        List<GradeScaleMaster> feederScales = resolveScales(dto.proposedFeederScaleIds(), feederGroup, "feeder");
        List<GradeScaleMaster> targetScales = resolveScales(dto.proposedTargetScaleIds(), targetGroup, "target");

        validateOneStepRule(feederScales, targetScales, targetGroup);

        request.setProposedRuleSetCode(dto.proposedRuleSetCode());
        request.setProposedTitle(dto.proposedTitle());
        request.setProposedCadre(dto.proposedCadre());
        request.setProposedFeederGroup(feederGroup);
        request.setProposedTargetGroup(targetGroup);
        request.setProposedPromotionMode(dto.proposedPromotionMode());
        request.setProposedEffectiveFrom(dto.proposedEffectiveFrom());
        request.setProposedEffectiveTo(dto.proposedEffectiveTo());
        request.setProposedSourceReference(dto.proposedSourceReference());
        request.setProposedRemarks(dto.proposedRemarks());
        setProposedScope(request, dto.proposedDepartmentId(), dto.proposedRoId(), dto.proposedDpcId());
        request.getProposedFeederScales().addAll(feederScales);
        request.getProposedTargetScales().addAll(targetScales);
    }

    private void populateAmendFields(RpRuleSetRequest request, RpRuleSetRequestDto dto) {
        // Control 3: amendment effective date is mandatory and must advance the timeline
        if (dto.proposedEffectiveFrom() == null) {
            throw new MasterDataValidationException(
                    "AMEND_RULE requires proposedEffectiveFrom to define the new version's start date.");
        }
        RpPromotionRuleSet existing = request.getTargetRuleSet();
        if (existing != null && !dto.proposedEffectiveFrom().isAfter(existing.getEffectiveFrom())) {
            throw new MasterDataValidationException(
                    "Amendment effective_from (" + dto.proposedEffectiveFrom() + ") must be strictly after "
                    + "the existing rule's effective_from (" + existing.getEffectiveFrom() + ").");
        }
        request.setProposedEffectiveFrom(dto.proposedEffectiveFrom());
        request.setProposedEffectiveTo(dto.proposedEffectiveTo());

        // For AMEND_RULE only validate/set the non-null proposed fields
        if (dto.proposedFeederGroupId() != null || dto.proposedTargetGroupId() != null
                || dto.proposedPromotionMode() != null) {
            Long feederId = dto.proposedFeederGroupId() != null
                    ? dto.proposedFeederGroupId()
                    : request.getTargetRuleSet().getFeederGroup().getId();
            Long targetId = dto.proposedTargetGroupId() != null
                    ? dto.proposedTargetGroupId()
                    : request.getTargetRuleSet().getTargetGroup().getId();
            RpPromotionMode mode = dto.proposedPromotionMode() != null
                    ? dto.proposedPromotionMode()
                    : request.getTargetRuleSet().getPromotionMode();

            SanctionedScaleGroup feederGroup = findGroupOrThrow(feederId);
            SanctionedScaleGroup targetGroup = findGroupOrThrow(targetId);
            validateInSituGroupMatch(mode, feederGroup, targetGroup);
            validateSameCadre(feederGroup, targetGroup);
            request.setProposedFeederGroup(feederGroup);
            request.setProposedTargetGroup(targetGroup);
            request.setProposedPromotionMode(mode);
        }

        if (dto.proposedFeederScaleIds() != null && !dto.proposedFeederScaleIds().isEmpty()) {
            SanctionedScaleGroup fg = request.getProposedFeederGroup() != null
                    ? request.getProposedFeederGroup()
                    : request.getTargetRuleSet().getFeederGroup();
            SanctionedScaleGroup tg = request.getProposedTargetGroup() != null
                    ? request.getProposedTargetGroup()
                    : request.getTargetRuleSet().getTargetGroup();
            List<GradeScaleMaster> feederScales = resolveScales(dto.proposedFeederScaleIds(), fg, "feeder");
            List<GradeScaleMaster> targetScales = dto.proposedTargetScaleIds() != null
                    ? resolveScales(dto.proposedTargetScaleIds(), tg, "target")
                    : new ArrayList<>(request.getTargetRuleSet().getTargetScales());
            validateOneStepRule(feederScales, targetScales, tg);
            request.getProposedFeederScales().clear();
            request.getProposedFeederScales().addAll(feederScales);
        } else if (dto.proposedTargetScaleIds() != null && !dto.proposedTargetScaleIds().isEmpty()) {
            SanctionedScaleGroup fg = request.getProposedFeederGroup() != null
                    ? request.getProposedFeederGroup()
                    : request.getTargetRuleSet().getFeederGroup();
            SanctionedScaleGroup tg = request.getProposedTargetGroup() != null
                    ? request.getProposedTargetGroup()
                    : request.getTargetRuleSet().getTargetGroup();
            List<GradeScaleMaster> feederScales = new ArrayList<>(request.getTargetRuleSet().getFeederScales());
            List<GradeScaleMaster> targetScales = resolveScales(dto.proposedTargetScaleIds(), tg, "target");
            validateOneStepRule(feederScales, targetScales, tg);
            request.getProposedTargetScales().clear();
            request.getProposedTargetScales().addAll(targetScales);
        }

        if (dto.proposedTitle() != null) request.setProposedTitle(dto.proposedTitle());
        // proposedEffectiveFrom / proposedEffectiveTo already set unconditionally above
        if (dto.proposedSourceReference() != null) request.setProposedSourceReference(dto.proposedSourceReference());
        if (dto.proposedRemarks() != null) request.setProposedRemarks(dto.proposedRemarks());

        if (dto.proposedDepartmentId() != null || dto.proposedRoId() != null || dto.proposedDpcId() != null) {
            validateScopeExclusivity(dto.proposedDepartmentId(), dto.proposedRoId(), dto.proposedDpcId());
            setProposedScope(request, dto.proposedDepartmentId(), dto.proposedRoId(), dto.proposedDpcId());
        }
    }

    // ---------------------------------------------------------------- Checker: approve

    @Transactional
    public RpRuleSetRequestResponse approve(Long requestId, Long expectedVersion,
                                             String remarks, String approverUsername) {
        RpRuleSetRequest request = findRequestOrThrow(requestId);
        checkVersion(request, expectedVersion);
        requireSubmitted(request, "approved");

        if (request.getSubmittedBy() != null && request.getSubmittedBy().equals(approverUsername)) {
            throw new BusinessRuleViolationException(
                    "Self-approval is not permitted: request " + request.getRequestNumber()
                            + " was submitted by the same user.");
        }

        RpPromotionRuleSet ruleSet = switch (request.getRequestType()) {
            case CREATE_RULE   -> applyCreate(request);
            case AMEND_RULE    -> applyAmend(request);
            case ACTIVATE_RULE -> applyLifecycle(request, RpRuleSetStatus.ACTIVE, "activate");
            case DEACTIVATE_RULE -> applyLifecycle(request, RpRuleSetStatus.INACTIVE, "deactivate");
        };

        request.setStatus(RpRuleSetRequestStatus.APPROVED);
        request.setReviewedBy(approverUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);

        String auditType = switch (request.getRequestType()) {
            case CREATE_RULE -> "RP_RULE_APPROVED";
            case AMEND_RULE -> "RP_RULE_AMENDED";
            case ACTIVATE_RULE -> "RP_RULE_ACTIVATED";
            case DEACTIVATE_RULE -> "RP_RULE_DEACTIVATED";
        };
        auditRepository.save(new RpAuditEvent(auditType, ruleSet, approverUsername,
                request.getRequestNumber(), null, ruleSet.getStatus().name(), remarks));

        return RpRuleSetRequestResponse.from(request);
    }

    private RpPromotionRuleSet applyCreate(RpRuleSetRequest request) {
        if (ruleSetRepository.existsByRuleSetCode(request.getProposedRuleSetCode())) {
            throw new MasterDataConflictException(
                    "Rule set code '" + request.getProposedRuleSetCode() + "' was taken after submission.");
        }
        // Control 4: re-validate cadre consistency at approval time (defence against stale state)
        if (request.getProposedFeederGroup() != null && request.getProposedTargetGroup() != null) {
            validateSameCadre(request.getProposedFeederGroup(), request.getProposedTargetGroup());
        }
        RpPromotionRuleSet rs = new RpPromotionRuleSet(
                request.getProposedRuleSetCode(),
                request.getProposedTitle(),
                request.getProposedCadre(),
                request.getProposedDepartment(),
                request.getProposedRegionalOffice(),
                request.getProposedDpc(),
                request.getProposedFeederGroup(),
                request.getProposedTargetGroup(),
                request.getProposedPromotionMode(),
                request.getProposedEffectiveFrom(),
                request.getProposedEffectiveTo(),
                request.getProposedSourceReference(),
                request.getProposedRemarks()
        );
        RpPromotionRuleSet saved = ruleSetRepository.save(rs);
        saved.getFeederScales().addAll(request.getProposedFeederScales());
        saved.getTargetScales().addAll(request.getProposedTargetScales());
        return saved;
    }

    private RpPromotionRuleSet applyAmend(RpRuleSetRequest request) {
        RpPromotionRuleSet old = findRuleSetOrThrow(request.getTargetRuleSet().getId());

        if (request.getProposedEffectiveFrom() == null) {
            throw new MasterDataValidationException(
                    "AMEND_RULE requires proposedEffectiveFrom to define the new version's start date.");
        }
        LocalDate newFrom = request.getProposedEffectiveFrom();
        if (!newFrom.isAfter(old.getEffectiveFrom())) {
            throw new MasterDataValidationException(
                    "Amendment effective_from (" + newFrom + ") must be strictly after the "
                            + "existing rule's effective_from (" + old.getEffectiveFrom() + ").");
        }

        // Resolve effective state for new version: proposed if non-null, else inherit from old
        Cadre cadre = request.getProposedCadre() != null ? request.getProposedCadre() : old.getCadre();
        SanctionedScaleGroup feederGroup = request.getProposedFeederGroup() != null
                ? request.getProposedFeederGroup() : old.getFeederGroup();
        SanctionedScaleGroup targetGroup = request.getProposedTargetGroup() != null
                ? request.getProposedTargetGroup() : old.getTargetGroup();
        RpPromotionMode mode = request.getProposedPromotionMode() != null
                ? request.getProposedPromotionMode() : old.getPromotionMode();
        LocalDate newTo = request.getProposedEffectiveTo();
        String title = request.getProposedTitle() != null ? request.getProposedTitle() : old.getTitle();
        String sourceRef = request.getProposedSourceReference() != null
                ? request.getProposedSourceReference() : old.getSourceReference();
        String remarks = request.getProposedRemarks() != null
                ? request.getProposedRemarks() : old.getRemarks();
        Department dept = request.getProposedDepartment() != null
                ? request.getProposedDepartment() : old.getDepartment();
        RegionalOffice ro = request.getProposedRegionalOffice() != null
                ? request.getProposedRegionalOffice() : old.getRegionalOffice();
        DepartmentalPurchaseCentre dpc = request.getProposedDpc() != null
                ? request.getProposedDpc() : old.getDpc();
        List<GradeScaleMaster> feederScales = !request.getProposedFeederScales().isEmpty()
                ? request.getProposedFeederScales() : new ArrayList<>(old.getFeederScales());
        List<GradeScaleMaster> targetScales = !request.getProposedTargetScales().isEmpty()
                ? request.getProposedTargetScales() : new ArrayList<>(old.getTargetScales());

        // Re-validate at approval time (defence against stale state)
        validateInSituGroupMatch(mode, feederGroup, targetGroup);
        validateSameCadre(feederGroup, targetGroup);
        validateOneStepRule(feederScales, targetScales, targetGroup);
        if (newTo != null && newTo.isBefore(newFrom)) {
            throw new MasterDataValidationException(
                    "Proposed effective_to (" + newTo + ") must be >= proposed effective_from (" + newFrom + ").");
        }

        // Determine new rule code
        String newCode = request.getProposedRuleSetCode() != null
                ? request.getProposedRuleSetCode()
                : generateAmendedRuleCode(old.getRuleSetCode(), request.getRequestNumber());
        if (ruleSetRepository.existsByRuleSetCode(newCode)) {
            throw new MasterDataConflictException("Rule set code '" + newCode + "' is already in use. "
                    + "Provide an explicit proposedRuleSetCode for this amendment.");
        }

        // Close the old version and flush before inserting the new one (avoids EXCLUDE overlap)
        old.setEffectiveTo(newFrom.minusDays(1));
        ruleSetRepository.saveAndFlush(old);

        // Create new approved version with predecessor linkage
        RpPromotionRuleSet newVersion = new RpPromotionRuleSet(
                newCode, title, cadre, dept, ro, dpc,
                feederGroup, targetGroup, mode,
                newFrom, newTo, sourceRef, remarks);
        newVersion.setPredecessorId(old.getId());

        RpPromotionRuleSet saved = ruleSetRepository.save(newVersion);
        saved.getFeederScales().addAll(feederScales);
        saved.getTargetScales().addAll(targetScales);
        return saved;
    }

    private RpPromotionRuleSet applyLifecycle(RpRuleSetRequest request,
                                               RpRuleSetStatus targetStatus, String action) {
        RpPromotionRuleSet rs = findRuleSetOrThrow(request.getTargetRuleSet().getId());
        if (rs.getStatus() == targetStatus) {
            throw new BusinessRuleViolationException(
                    "Rule set " + rs.getRuleSetCode() + " is already " + targetStatus.name().toLowerCase() + ".");
        }
        rs.setStatus(targetStatus);
        return rs;
    }

    // ---------------------------------------------------------------- Checker: reject / return

    @Transactional
    public RpRuleSetRequestResponse reject(Long requestId, Long expectedVersion,
                                            String remarks, String reviewerUsername) {
        RpRuleSetRequest request = findRequestOrThrow(requestId);
        checkVersion(request, expectedVersion);
        requireSubmitted(request, "rejected");
        request.setStatus(RpRuleSetRequestStatus.REJECTED);
        request.setReviewedBy(reviewerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        auditRepository.save(new RpAuditEvent("RP_REQUEST_REJECTED",
                request.getTargetRuleSet(), reviewerUsername,
                request.getRequestNumber(), null, null, remarks));
        return RpRuleSetRequestResponse.from(request);
    }

    @Transactional
    public RpRuleSetRequestResponse returnToMaker(Long requestId, Long expectedVersion,
                                                   String remarks, String reviewerUsername) {
        RpRuleSetRequest request = findRequestOrThrow(requestId);
        checkVersion(request, expectedVersion);
        requireSubmitted(request, "returned");
        if (remarks == null || remarks.isBlank()) {
            throw new MasterDataValidationException("Return remarks are required.");
        }
        request.setStatus(RpRuleSetRequestStatus.RETURNED);
        request.setReviewedBy(reviewerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        auditRepository.save(new RpAuditEvent("RP_REQUEST_RETURNED",
                request.getTargetRuleSet(), reviewerUsername,
                request.getRequestNumber(), null, null, remarks));
        return RpRuleSetRequestResponse.from(request);
    }

    // ---------------------------------------------------------------- Maker: resubmit / withdraw

    @Transactional
    public RpRuleSetRequestResponse resubmit(Long requestId, String requesterUsername) {
        RpRuleSetRequest request = findRequestOrThrow(requestId);
        if (request.getStatus() != RpRuleSetRequestStatus.RETURNED) {
            throw new BusinessRuleViolationException("Only RETURNED requests may be resubmitted.");
        }
        if (!requesterUsername.equals(request.getSubmittedBy())) {
            throw new BusinessRuleViolationException("Only the original submitter may resubmit this request.");
        }
        if (request.getTargetRuleSet() != null && requestRepository.existsByTargetRuleSet_IdAndStatus(
                request.getTargetRuleSet().getId(), RpRuleSetRequestStatus.SUBMITTED)) {
            throw new MasterDataConflictException("Another submitted request already exists for this rule set.");
        }
        request.setStatus(RpRuleSetRequestStatus.SUBMITTED);
        request.setReviewedBy(null);
        request.setReviewedAt(null);
        request.setReviewRemarks(null);
        return RpRuleSetRequestResponse.from(request);
    }

    @Transactional
    public RpRuleSetRequestResponse withdraw(Long requestId, String requesterUsername) {
        RpRuleSetRequest request = findRequestOrThrow(requestId);
        requireSubmitted(request, "withdrawn");
        if (!requesterUsername.equals(request.getSubmittedBy())) {
            throw new BusinessRuleViolationException(
                    "Only the original submitter may withdraw request " + request.getRequestNumber() + ".");
        }
        request.setStatus(RpRuleSetRequestStatus.WITHDRAWN);
        auditRepository.save(new RpAuditEvent("RP_REQUEST_WITHDRAWN",
                request.getTargetRuleSet(), requesterUsername,
                request.getRequestNumber(), null, null, null));
        return RpRuleSetRequestResponse.from(request);
    }

    // ---------------------------------------------------------------- Preview

    public RpPromotionPathPreviewResponse preview(Long feederGroupId, Long targetGroupId,
                                                    Long feederScaleId, Long targetScaleId,
                                                    LocalDate asOf) {
        return preview(feederGroupId, targetGroupId, feederScaleId, targetScaleId,
                null, null, null, asOf);
    }

    /** Exact-scope, read-only path preview. A missing scope means organisation-wide only. */
    public RpPromotionPathPreviewResponse preview(Long feederGroupId, Long targetGroupId,
                                                    Long feederScaleId, Long targetScaleId,
                                                    Long departmentId, Long roId, Long dpcId,
                                                    LocalDate asOf) {
        LocalDate date = asOf != null ? asOf : LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        List<String> rejections = new ArrayList<>();

        validateScopeExclusivity(departmentId, roId, dpcId);

        if (feederGroupId == null || targetGroupId == null) {
            rejections.add("Both feederGroupId and targetGroupId are required.");
            return emptyPreview(rejections);
        }

        SanctionedScaleGroup feederGroup = groupRepository.findById(feederGroupId).orElse(null);
        SanctionedScaleGroup targetGroup = groupRepository.findById(targetGroupId).orElse(null);
        if (feederGroup == null) rejections.add("Feeder sanctioned group not found: " + feederGroupId);
        if (targetGroup == null) rejections.add("Target sanctioned group not found: " + targetGroupId);
        if (!rejections.isEmpty()) return emptyPreview(rejections);

        List<RpPromotionRuleSet> candidates = ruleSetRepository.findActiveForPath(
                feederGroupId, targetGroupId, departmentId, roId, dpcId, date);

        if (candidates.isEmpty()) {
            rejections.add("No active approved R&P promotion rule exists for path "
                    + feederGroup.getGroupCode() + " → " + targetGroup.getGroupCode()
                    + " as of " + date + ".");
            return buildPreview(false, null, targetGroup, date, false, rejections, assignmentRepository, asOfRepository);
        }

        if (candidates.size() > 1) {
            rejections.add("Ambiguous: " + candidates.size() + " overlapping active rules found for this path as of "
                    + date + ". Review and correct the rule configuration.");
            return buildPreview(false, null, targetGroup, date, false, rejections, assignmentRepository, asOfRepository);
        }

        RpPromotionRuleSet rule = candidates.get(0);

        // Control 1: feeder grade scale must be explicitly listed in the rule's feeder-scale set
        if (feederScaleId != null) {
            boolean feederScalePresent = rule.getFeederScales().stream()
                    .anyMatch(gs -> gs.getId().equals(feederScaleId));
            if (!feederScalePresent) {
                GradeScaleMaster requestedFeeder = gradeScaleRepository.findById(feederScaleId).orElse(null);
                String feederLabel = requestedFeeder != null ? requestedFeeder.getScaleCode() : feederScaleId.toString();
                rejections.add("Feeder grade scale '" + feederLabel
                        + "' is not explicitly listed in rule " + rule.getRuleSetCode()
                        + ". Permitted feeder scales: "
                        + rule.getFeederScales().stream().map(GradeScaleMaster::getScaleCode).toList()
                        + ". The employee's substantive feeder grade must be explicitly covered by an approved rule.");
            }
        }

        boolean targetScalePermitted = false;
        if (targetScaleId != null) {
            targetScalePermitted = rule.getTargetScales().stream()
                    .anyMatch(gs -> gs.getId().equals(targetScaleId));
            if (!targetScalePermitted) {
                GradeScaleMaster requested = gradeScaleRepository.findById(targetScaleId).orElse(null);
                String scaleLabel = requested != null ? requested.getScaleCode() : targetScaleId.toString();
                rejections.add("Target grade scale '" + scaleLabel
                        + "' is not listed in rule " + rule.getRuleSetCode()
                        + ". Permitted target scales: "
                        + rule.getTargetScales().stream().map(GradeScaleMaster::getScaleCode).toList());
            }
        } else {
            targetScalePermitted = true; // no specific target scale requested — path check only
        }

        return buildPreview(true, rule, targetGroup, date, targetScalePermitted, rejections,
                assignmentRepository, asOfRepository);
    }

    private static RpPromotionPathPreviewResponse emptyPreview(List<String> rejections) {
        return new RpPromotionPathPreviewResponse(false, null, null, null, null, null,
                false, 0, 0L, 0L, rejections);
    }

    private static RpPromotionPathPreviewResponse buildPreview(
            boolean pathExists, RpPromotionRuleSet rule,
            SanctionedScaleGroup targetGroup, LocalDate asOf,
            boolean targetScalePermitted, List<String> rejections,
            PostScaleGroupAssignmentRepository assignmentRepo,
            SanctionedScaleGroupAsOfRepository asOfRepo) {

        int sanctionedCount = 0;
        long seatsActive = 0L;
        long seatsVacant = 0L;

        if (targetGroup != null) {
            sanctionedCount = asOfRepo.findEffective(targetGroup.getId(), asOf)
                    .map(s -> s.getSanctionedCount())
                    .orElse(targetGroup.getSanctionedNumber());
            List<in.gov.jci.hrms.entity.PostScaleGroupAssignment> assignments =
                    assignmentRepo.findCurrentForGroup(targetGroup.getId(), asOf);
            seatsActive = assignments.stream()
                    .filter(a -> a.getPost() != null && a.getPost().isActive())
                    .count();
            seatsVacant = assignments.stream()
                    .filter(a -> a.getPost() != null && a.getPost().isActive()
                            && VacancyStatus.VACANT.equals(a.getPost().getVacancyStatus()))
                    .count();
        }

        return new RpPromotionPathPreviewResponse(
                pathExists,
                rule != null ? rule.getRuleSetCode() : null,
                rule != null ? rule.getTitle() : null,
                rule != null ? rule.getEffectiveFrom() : null,
                rule != null ? rule.getEffectiveTo() : null,
                rule != null ? rule.getPromotionMode().name() : null,
                targetScalePermitted,
                sanctionedCount,
                seatsActive,
                seatsVacant,
                rejections
        );
    }

    // ---------------------------------------------------------------- Helpers

    /**
     * One-step invariant: for each feeder scale at hierarchyLevel H, if the target group
     * contains any grade at H+1, then this rule's target scales must not include any grade
     * at level > H+1.  This prevents E0 → E2 when E1 is available in the target group.
     */
    private void validateOneStepRule(List<GradeScaleMaster> feederScales,
                                      List<GradeScaleMaster> targetScales,
                                      SanctionedScaleGroup targetGroup) {
        if (feederScales.isEmpty() || targetScales.isEmpty()) return;

        // Collect all grade levels present in the target group
        Set<Integer> targetGroupLevels = targetGroup.getGradeScales().stream()
                .map(sg -> sg.getGradeScale().getHierarchyLevel())
                .collect(Collectors.toSet());

        Set<Integer> targetRuleLevels = targetScales.stream()
                .map(GradeScaleMaster::getHierarchyLevel)
                .collect(Collectors.toSet());

        for (GradeScaleMaster feeder : feederScales) {
            int H = feeder.getHierarchyLevel();
            boolean intermediateExists = targetGroupLevels.contains(H + 1);
            if (intermediateExists) {
                // Target scales may not skip over the intermediate level
                boolean skipsIntermediate = targetRuleLevels.stream().anyMatch(level -> level > H + 1);
                if (skipsIntermediate) {
                    throw new MasterDataValidationException(
                            "One-step promotion rule violated: feeder scale '" + feeder.getScaleCode()
                                    + "' (level " + H + ") — target group contains grade at level " + (H + 1)
                                    + ", so target scales in this rule must not exceed level " + (H + 1)
                                    + ". Direct promotion from " + feeder.getScaleCode()
                                    + " to a grade two or more levels higher is not permitted.");
                }
            }
        }
    }

    private List<GradeScaleMaster> resolveScales(List<Long> ids,
                                                   SanctionedScaleGroup group,
                                                   String role) {
        if (ids == null || ids.isEmpty()) return new ArrayList<>();

        Set<Long> groupScaleIds = group.getGradeScales().stream()
                .map(sg -> sg.getGradeScale().getId())
                .collect(Collectors.toSet());

        List<GradeScaleMaster> result = new ArrayList<>();
        for (Long id : ids) {
            GradeScaleMaster gs = gradeScaleRepository.findById(id)
                    .orElseThrow(() -> new MasterDataNotFoundException("GradeScaleMaster", id));
            if (!groupScaleIds.contains(id)) {
                throw new MasterDataValidationException(
                        "Grade scale " + gs.getScaleCode() + " is not a member of the "
                                + role + " group " + group.getGroupCode() + ".");
            }
            result.add(gs);
        }
        return result;
    }

    /** Control 4: feeder and target sanctioned groups must belong to the same cadre. */
    private void validateSameCadre(SanctionedScaleGroup feederGroup, SanctionedScaleGroup targetGroup) {
        if (feederGroup.getCadre() != targetGroup.getCadre()) {
            throw new MasterDataValidationException(
                    "Cross-cadre promotion rules are not permitted. Feeder group '"
                            + feederGroup.getGroupCode() + "' is cadre " + feederGroup.getCadre()
                            + " but target group '" + targetGroup.getGroupCode()
                            + "' is cadre " + targetGroup.getCadre()
                            + ". Both groups must belong to the same cadre.");
        }
    }

    private String generateAmendedRuleCode(String baseCode, String requestNumber) {
        String suffix = "-A" + requestNumber.replaceAll(".*-(\\d+)$", "$1");
        int maxBase = 30 - suffix.length();
        String base = baseCode.length() <= maxBase ? baseCode : baseCode.substring(0, maxBase);
        return base + suffix;
    }

    private void validateInSituGroupMatch(RpPromotionMode mode,
                                           SanctionedScaleGroup feeder,
                                           SanctionedScaleGroup target) {
        if (mode == RpPromotionMode.IN_SITU && !feeder.getId().equals(target.getId())) {
            throw new MasterDataValidationException(
                    "IN_SITU promotion rule requires feeder group and target group to be the same. "
                            + "Feeder: " + feeder.getGroupCode() + ", Target: " + target.getGroupCode() + ".");
        }
    }

    private void validateScopeExclusivity(Long deptId, Long roId, Long dpcId) {
        int count = (deptId != null ? 1 : 0) + (roId != null ? 1 : 0) + (dpcId != null ? 1 : 0);
        if (count > 1) {
            throw new MasterDataValidationException(
                    "At most one scope dimension (department, regional office, DPC) may be set.");
        }
    }

    private void setProposedScope(RpRuleSetRequest request, Long deptId, Long roId, Long dpcId) {
        if (deptId != null) {
            request.setProposedDepartment(departmentRepository.findById(deptId)
                    .orElseThrow(() -> new MasterDataNotFoundException("Department", deptId)));
        }
        if (roId != null) {
            request.setProposedRegionalOffice(roRepository.findById(roId)
                    .orElseThrow(() -> new MasterDataNotFoundException("RegionalOffice", roId)));
        }
        if (dpcId != null) {
            request.setProposedDpc(dpcRepository.findById(dpcId)
                    .orElseThrow(() -> new MasterDataNotFoundException("DepartmentalPurchaseCentre", dpcId)));
        }
    }

    private SanctionedScaleGroup findGroupOrThrow(Long id) {
        return groupRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroup", id));
    }

    private RpPromotionRuleSet findRuleSetOrThrow(Long id) {
        return ruleSetRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("RpPromotionRuleSet", id));
    }

    private RpRuleSetRequest findRequestOrThrow(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("RpRuleSetRequest", id));
    }

    private void requireSubmitted(RpRuleSetRequest request, String action) {
        if (request.getStatus() != RpRuleSetRequestStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Request " + request.getRequestNumber() + " cannot be " + action
                            + ": current status is " + request.getStatus().name() + ".");
        }
    }

    private void checkVersion(RpRuleSetRequest request, Long expectedVersion) {
        if (expectedVersion == null) return;
        long current = request.getVersion() != null ? request.getVersion() : 0L;
        if (expectedVersion != current) {
            throw new ConcurrencyConflictException(
                    "Request " + request.getRequestNumber() + " was modified concurrently. "
                            + "Expected version " + expectedVersion + " but found " + current + ".");
        }
    }

    private void requireField(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new MasterDataValidationException(fieldName + " is required for CREATE_RULE.");
        }
    }

    private void requireNotNull(Object value, String fieldName) {
        if (value == null) {
            throw new MasterDataValidationException(fieldName + " is required for CREATE_RULE.");
        }
    }

    private String generateRequestNumber() {
        return "RPRQ-%d-%06d".formatted(Year.now().getValue(), SEQUENCE.getAndIncrement());
    }
}
