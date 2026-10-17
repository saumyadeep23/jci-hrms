package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SanctionedStrengthApprovalDto;
import in.gov.jci.hrms.dto.SanctionedStrengthAsOfResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthGroupResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.SanctionedGroupRequestStatus;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupStatus;
import in.gov.jci.hrms.entity.SanctionedScaleGroup;
import in.gov.jci.hrms.entity.SanctionedScaleGroupAllowedCombination;
import in.gov.jci.hrms.entity.SanctionedScaleGroupGradeScale;
import in.gov.jci.hrms.entity.SanctionedScaleGroupRequest;
import in.gov.jci.hrms.entity.SanctionedScaleGroupRequestCombination;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupAsOfRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRequestRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class SanctionedStrengthService {

    private final SanctionedScaleGroupRepository groupRepository;
    private final SanctionedScaleGroupRequestRepository requestRepository;
    private final SanctionedScaleGroupAsOfRepository asOfRepository;
    private final DepartmentRepository departmentRepository;
    private final RegionalOfficeRepository roRepository;
    private final DepartmentalPurchaseCentreRepository dpcRepository;
    private final GradeScaleMasterRepository gradeScaleRepository;
    private final DesignationRepository designationRepository;

    public SanctionedStrengthService(
            SanctionedScaleGroupRepository groupRepository,
            SanctionedScaleGroupRequestRepository requestRepository,
            SanctionedScaleGroupAsOfRepository asOfRepository,
            DepartmentRepository departmentRepository,
            RegionalOfficeRepository roRepository,
            DepartmentalPurchaseCentreRepository dpcRepository,
            GradeScaleMasterRepository gradeScaleRepository,
            DesignationRepository designationRepository) {
        this.groupRepository = groupRepository;
        this.requestRepository = requestRepository;
        this.asOfRepository = asOfRepository;
        this.departmentRepository = departmentRepository;
        this.roRepository = roRepository;
        this.dpcRepository = dpcRepository;
        this.gradeScaleRepository = gradeScaleRepository;
        this.designationRepository = designationRepository;
    }

    // ---------------------------------------------------------------- Queries

    public Page<SanctionedStrengthGroupResponse> searchGroups(SanctionedGroupStatus status, Pageable pageable) {
        return groupRepository.search(status, pageable).map(SanctionedStrengthGroupResponse::from);
    }

    public SanctionedStrengthGroupResponse getGroupById(Long id) {
        return SanctionedStrengthGroupResponse.from(findGroupOrThrow(id));
    }

    public SanctionedStrengthAsOfResponse getSanctionedCountAsOf(Long groupId, LocalDate onDate) {
        findGroupOrThrow(groupId);
        LocalDate date = onDate != null ? onDate : LocalDate.now();
        return asOfRepository.findEffective(groupId, date)
                .map(value -> SanctionedStrengthAsOfResponse.from(value, date))
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroup approved state", groupId));
    }

    public Page<SanctionedStrengthRequestResponse> searchRequests(
            SanctionedGroupRequestStatus status, SanctionedGroupRequestType requestType,
            String submittedBy, String requestNumber, Pageable pageable) {
        return requestRepository.search(status, requestType, submittedBy, requestNumber, pageable)
                .map(SanctionedStrengthRequestResponse::from);
    }

    public SanctionedStrengthRequestResponse getRequestById(Long id) {
        return SanctionedStrengthRequestResponse.from(findRequestOrThrow(id));
    }

    // ---------------------------------------------------------------- Maker: submit

    @Transactional
    public SanctionedStrengthRequestResponse submit(SanctionedStrengthRequestDto dto, String submitterUsername) {
        if (dto.requestType() == null) {
            throw new MasterDataValidationException("requestType is required");
        }

        SanctionedScaleGroup targetGroup = null;
        if (dto.requestType() != SanctionedGroupRequestType.CREATE_GROUP) {
            if (dto.targetGroupId() == null) {
                throw new MasterDataValidationException("targetGroupId is required for " + dto.requestType());
            }
            targetGroup = findGroupOrThrow(dto.targetGroupId());
            if (requestRepository.existsByTargetGroup_IdAndStatus(targetGroup.getId(), SanctionedGroupRequestStatus.SUBMITTED)) {
                throw new MasterDataConflictException(
                        "A pending request already exists for group " + targetGroup.getGroupCode()
                                + ". Resolve it before raising another.");
            }
        }

        String requestNumber = generateRequestNumber();
        SanctionedScaleGroupRequest request = new SanctionedScaleGroupRequest(
                requestNumber, dto.requestType(), targetGroup);

        switch (dto.requestType()) {
            case CREATE_GROUP -> populateCreateFields(request, dto);
            case AMEND_GROUP  -> populateAmendFields(request, dto);
            case ACTIVATE_GROUP, DEACTIVATE_GROUP -> {
                // No proposed fields needed — target group is sufficient
            }
        }

        request.setSubmittedBy(submitterUsername);
        request.setSubmittedAt(Instant.now());

        SanctionedScaleGroupRequest saved = requestRepository.save(request);
        return SanctionedStrengthRequestResponse.from(saved);
    }

    private void populateCreateFields(SanctionedScaleGroupRequest request, SanctionedStrengthRequestDto dto) {
        if (dto.proposedGroupCode() == null || dto.proposedGroupCode().isBlank()) {
            throw new MasterDataValidationException("proposedGroupCode is required for CREATE_GROUP");
        }
        if (groupRepository.existsByGroupCode(dto.proposedGroupCode())) {
            throw new MasterDataConflictException("Group code '" + dto.proposedGroupCode() + "' is already in use");
        }
        if (dto.proposedTitle() == null || dto.proposedTitle().isBlank()) {
            throw new MasterDataValidationException("proposedTitle is required for CREATE_GROUP");
        }
        if (dto.proposedCadre() == null) {
            throw new MasterDataValidationException("proposedCadre is required for CREATE_GROUP");
        }
        if (dto.proposedSanctionedNumber() == null || dto.proposedSanctionedNumber() < 0) {
            throw new MasterDataValidationException("proposedSanctionedNumber must be >= 0 for CREATE_GROUP");
        }
        if (dto.proposedEffectiveFrom() == null) {
            throw new MasterDataValidationException("proposedEffectiveFrom is required for CREATE_GROUP");
        }
        if (dto.proposedSourceReference() == null || dto.proposedSourceReference().isBlank()) {
            throw new MasterDataValidationException("proposedSourceReference is required for CREATE_GROUP");
        }
        validateScopeExclusivity(dto.proposedDepartmentId(), dto.proposedRoId(), dto.proposedDpcId());

        request.setProposedGroupCode(dto.proposedGroupCode());
        request.setProposedTitle(dto.proposedTitle());
        request.setProposedCadre(dto.proposedCadre());
        request.setProposedSanctionedNumber(dto.proposedSanctionedNumber());
        request.setProposedEffectiveFrom(dto.proposedEffectiveFrom());
        request.setProposedSourceReference(dto.proposedSourceReference());
        request.setProposedRemarks(dto.proposedRemarks());
        setProposedScope(request, dto.proposedDepartmentId(), dto.proposedRoId(), dto.proposedDpcId());
        addProposedGradeScales(request, dto.proposedGradeScaleIds());
        addProposedCombinations(request, dto.proposedCombinations(), dto.proposedGradeScaleIds());
    }

    private void populateAmendFields(SanctionedScaleGroupRequest request, SanctionedStrengthRequestDto dto) {
        if (dto.proposedSanctionedNumber() != null && dto.proposedSanctionedNumber() < 0) {
            throw new MasterDataValidationException("proposedSanctionedNumber must be >= 0");
        }
        request.setProposedTitle(dto.proposedTitle());
        request.setProposedSanctionedNumber(dto.proposedSanctionedNumber());
        request.setProposedEffectiveFrom(dto.proposedEffectiveFrom());
        request.setProposedSourceReference(dto.proposedSourceReference());
        request.setProposedRemarks(dto.proposedRemarks());
        addProposedGradeScales(request, dto.proposedGradeScaleIds());
        addProposedCombinations(request, dto.proposedCombinations(), dto.proposedGradeScaleIds());
    }

    private void addProposedGradeScales(SanctionedScaleGroupRequest request, List<Long> gradeScaleIds) {
        if (gradeScaleIds == null) return;
        for (Long gsId : gradeScaleIds) {
            GradeScaleMaster gs = gradeScaleRepository.findById(gsId)
                    .orElseThrow(() -> new MasterDataNotFoundException("GradeScaleMaster", gsId));
            request.getProposedGradeScales().add(gs);
        }
    }

    private void addProposedCombinations(SanctionedScaleGroupRequest request,
                                          List<SanctionedStrengthRequestDto.AllowedCombinationDto> combos,
                                          List<Long> gradeScaleIds) {
        if (combos == null) return;
        Set<Long> designationIds = new HashSet<>();
        for (var combo : combos) {
            if (gradeScaleIds != null && !gradeScaleIds.contains(combo.gradeScaleId())) {
                throw new MasterDataValidationException(
                        "Combination grade scale ID " + combo.gradeScaleId()
                                + " is not in the proposed grade scales for this group");
            }
            Designation desig = designationRepository.findById(combo.designationId())
                    .orElseThrow(() -> new MasterDataNotFoundException("Designation", combo.designationId()));
            GradeScaleMaster gs = gradeScaleRepository.findById(combo.gradeScaleId())
                    .orElseThrow(() -> new MasterDataNotFoundException("GradeScaleMaster", combo.gradeScaleId()));
            if (!designationIds.add(desig.getId())) {
                throw new MasterDataValidationException("A designation can be used only once in a sanctioned-strength combination");
            }
            if (desig.getGradeScale() == null || !desig.getGradeScale().getId().equals(gs.getId())) {
                throw new MasterDataValidationException("Designation " + desig.getTitle()
                        + " does not belong to the selected grade scale");
            }
            if (request.getProposedDepartment() != null
                    && (desig.getDepartment() == null
                    || !desig.getDepartment().getId().equals(request.getProposedDepartment().getId()))) {
                throw new MasterDataValidationException("Designation " + desig.getTitle()
                        + " does not belong to the selected department");
            }
            request.getProposedCombinations().add(new SanctionedScaleGroupRequestCombination(request, desig, gs));
        }
    }

    // ---------------------------------------------------------------- Checker: approve

    @Transactional
    public SanctionedStrengthRequestResponse approve(Long requestId, Long expectedVersion,
                                                      String remarks, String approverUsername) {
        SanctionedScaleGroupRequest request = findRequestOrThrow(requestId);
        checkVersion(request, expectedVersion);
        requireSubmitted(request, "approved");

        if (request.getSubmittedBy() != null && request.getSubmittedBy().equals(approverUsername)) {
            throw new BusinessRuleViolationException(
                    "Self-approval is not permitted: request " + request.getRequestNumber()
                            + " was submitted by the same user.");
        }

        SanctionedScaleGroup group = switch (request.getRequestType()) {
            case CREATE_GROUP -> applyCreateGroup(request);
            case AMEND_GROUP -> applyAmendGroup(request);
            case ACTIVATE_GROUP -> applyLifecycle(request, SanctionedGroupStatus.ACTIVE, "activate");
            case DEACTIVATE_GROUP -> applyLifecycle(request, SanctionedGroupStatus.INACTIVE, "deactivate");
        };

        request.setStatus(SanctionedGroupRequestStatus.APPROVED);
        request.setReviewedBy(approverUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        if (request.getRequestType() == SanctionedGroupRequestType.CREATE_GROUP
                || request.getRequestType() == SanctionedGroupRequestType.AMEND_GROUP) {
            recordApprovedAsOf(group, request);
        }
        return SanctionedStrengthRequestResponse.from(request);
    }

    private SanctionedScaleGroup applyCreateGroup(SanctionedScaleGroupRequest request) {
        if (groupRepository.existsByGroupCode(request.getProposedGroupCode())) {
            throw new MasterDataConflictException(
                    "Group code '" + request.getProposedGroupCode() + "' was taken after submission.");
        }
        SanctionedScaleGroup group = new SanctionedScaleGroup(
                request.getProposedGroupCode(),
                request.getProposedTitle(),
                request.getProposedCadre(),
                request.getProposedDepartment(),
                request.getProposedRegionalOffice(),
                request.getProposedDpc(),
                request.getProposedSanctionedNumber(),
                request.getProposedEffectiveFrom(),
                request.getProposedSourceReference(),
                request.getProposedRemarks()
        );
        SanctionedScaleGroup saved = groupRepository.save(group);
        for (GradeScaleMaster gs : request.getProposedGradeScales()) {
            saved.getGradeScales().add(new SanctionedScaleGroupGradeScale(saved, gs));
        }
        for (SanctionedScaleGroupRequestCombination c : request.getProposedCombinations()) {
            saved.getAllowedCombinations().add(
                    new SanctionedScaleGroupAllowedCombination(saved, c.getDesignation(), c.getGradeScale()));
        }
        return saved;
    }

    private SanctionedScaleGroup applyAmendGroup(SanctionedScaleGroupRequest request) {
        SanctionedScaleGroup group = findGroupOrThrow(request.getTargetGroup().getId());
        if (request.getProposedTitle() != null) group.setTitle(request.getProposedTitle());
        if (request.getProposedSanctionedNumber() != null) group.setSanctionedNumber(request.getProposedSanctionedNumber());
        if (request.getProposedEffectiveFrom() != null) group.setEffectiveFrom(request.getProposedEffectiveFrom());
        if (request.getProposedSourceReference() != null) group.setSourceReference(request.getProposedSourceReference());
        if (request.getProposedRemarks() != null) group.setRemarks(request.getProposedRemarks());

        if (!request.getProposedGradeScales().isEmpty()) {
            group.getGradeScales().clear();
            for (GradeScaleMaster gs : request.getProposedGradeScales()) {
                group.getGradeScales().add(new SanctionedScaleGroupGradeScale(group, gs));
            }
        }
        if (!request.getProposedCombinations().isEmpty()) {
            group.getAllowedCombinations().clear();
            for (SanctionedScaleGroupRequestCombination c : request.getProposedCombinations()) {
                group.getAllowedCombinations().add(
                        new SanctionedScaleGroupAllowedCombination(group, c.getDesignation(), c.getGradeScale()));
            }
        }
        return group;
    }

    private SanctionedScaleGroup applyLifecycle(SanctionedScaleGroupRequest request,
                                 SanctionedGroupStatus targetStatus, String action) {
        SanctionedScaleGroup group = findGroupOrThrow(request.getTargetGroup().getId());
        if (group.getStatus() == targetStatus) {
            throw new BusinessRuleViolationException(
                    "Group " + group.getGroupCode() + " is already " + targetStatus.name().toLowerCase() + ".");
        }
        group.setStatus(targetStatus);
        return group;
    }

    // ---------------------------------------------------------------- Checker: reject / Maker: withdraw

    @Transactional
    public SanctionedStrengthRequestResponse reject(Long requestId, Long expectedVersion,
                                                     String remarks, String reviewerUsername) {
        SanctionedScaleGroupRequest request = findRequestOrThrow(requestId);
        checkVersion(request, expectedVersion);
        requireSubmitted(request, "rejected");
        request.setStatus(SanctionedGroupRequestStatus.REJECTED);
        request.setReviewedBy(reviewerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        return SanctionedStrengthRequestResponse.from(request);
    }

    /** Checker sends a request back without polluting rejected-request audit metrics. */
    @Transactional
    public SanctionedStrengthRequestResponse returnToMaker(Long requestId, Long expectedVersion,
                                                            String remarks, String reviewerUsername) {
        SanctionedScaleGroupRequest request = findRequestOrThrow(requestId);
        checkVersion(request, expectedVersion);
        requireSubmitted(request, "returned");
        if (remarks == null || remarks.isBlank()) {
            throw new MasterDataValidationException("Return remarks are required.");
        }
        request.setStatus(SanctionedGroupRequestStatus.RETURNED);
        request.setReviewedBy(reviewerUsername);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        return SanctionedStrengthRequestResponse.from(request);
    }

    /** Returned requests retain their request number and may be resubmitted by the original maker. */
    @Transactional
    public SanctionedStrengthRequestResponse resubmit(Long requestId, String requesterUsername) {
        SanctionedScaleGroupRequest request = findRequestOrThrow(requestId);
        if (request.getStatus() != SanctionedGroupRequestStatus.RETURNED) {
            throw new BusinessRuleViolationException("Only RETURNED requests may be resubmitted.");
        }
        if (!requesterUsername.equals(request.getSubmittedBy())) {
            throw new BusinessRuleViolationException("Only the original submitter may resubmit this request.");
        }
        if (request.getTargetGroup() != null && requestRepository.existsByTargetGroup_IdAndStatus(
                request.getTargetGroup().getId(), SanctionedGroupRequestStatus.SUBMITTED)) {
            throw new MasterDataConflictException("Another submitted request already exists for this group.");
        }
        request.setStatus(SanctionedGroupRequestStatus.SUBMITTED);
        request.setReviewedBy(null);
        request.setReviewedAt(null);
        request.setReviewRemarks(null);
        return SanctionedStrengthRequestResponse.from(request);
    }

    @Transactional
    public SanctionedStrengthRequestResponse withdraw(Long requestId, String requesterUsername) {
        SanctionedScaleGroupRequest request = findRequestOrThrow(requestId);
        requireSubmitted(request, "withdrawn");
        if (!requesterUsername.equals(request.getSubmittedBy())) {
            throw new BusinessRuleViolationException(
                    "Only the original submitter may withdraw request " + request.getRequestNumber() + ".");
        }
        request.setStatus(SanctionedGroupRequestStatus.WITHDRAWN);
        return SanctionedStrengthRequestResponse.from(request);
    }

    // ---------------------------------------------------------------- Helpers

    private void setProposedScope(SanctionedScaleGroupRequest request,
                                   Long deptId, Long roId, Long dpcId) {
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

    private void validateScopeExclusivity(Long deptId, Long roId, Long dpcId) {
        int count = (deptId != null ? 1 : 0) + (roId != null ? 1 : 0) + (dpcId != null ? 1 : 0);
        if (count > 1) {
            throw new MasterDataValidationException(
                    "At most one scope dimension (department, regional office, DPC) may be set.");
        }
    }

    private SanctionedScaleGroup findGroupOrThrow(Long id) {
        return groupRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroup", id));
    }

    private SanctionedScaleGroupRequest findRequestOrThrow(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroupRequest", id));
    }

    private void requireSubmitted(SanctionedScaleGroupRequest request, String action) {
        if (request.getStatus() != SanctionedGroupRequestStatus.SUBMITTED) {
            throw new BusinessRuleViolationException(
                    "Request " + request.getRequestNumber() + " cannot be " + action
                            + ": current status is " + request.getStatus().name() + ".");
        }
    }

    private void recordApprovedAsOf(SanctionedScaleGroup group, SanctionedScaleGroupRequest request) {
        LocalDate start = request.getProposedEffectiveFrom() != null
                ? request.getProposedEffectiveFrom() : group.getEffectiveFrom();
        var previous = asOfRepository.findByGroup_IdOrderByEffectiveStartDateDesc(group.getId());
        if (!previous.isEmpty()) {
            var latest = previous.getFirst();
            if (!start.isAfter(latest.getEffectiveStartDate())) {
                throw new MasterDataValidationException("Effective date must be after the latest approved sanctioned-strength version.");
            }
            latest.setEffectiveEndDate(start.minusDays(1));
        }
        asOfRepository.save(new in.gov.jci.hrms.entity.SanctionedScaleGroupAsOf(
                group, start, group.getSanctionedNumber(), request));
    }

    private void checkVersion(SanctionedScaleGroupRequest request, Long expectedVersion) {
        if (expectedVersion == null) return;
        long current = request.getVersion() != null ? request.getVersion() : 0L;
        if (expectedVersion != current) {
            throw new ConcurrencyConflictException(
                    "Request " + request.getRequestNumber() + " was modified concurrently. "
                            + "Expected version " + expectedVersion + " but found " + current + ".");
        }
    }

    private String generateRequestNumber() {
        // A JVM-local counter restarts at one after every backend restart and then collides with
        // the unique request_number constraint. Derive the next yearly number from durable data,
        // matching the request-number strategy used by the other Post Management workflows.
        String prefix = "SSRQ-" + Year.now().getValue() + "-";
        long sequence = requestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", sequence);
    }
}
