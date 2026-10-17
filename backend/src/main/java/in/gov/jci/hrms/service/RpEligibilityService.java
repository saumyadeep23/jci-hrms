package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CandidateEligibilityEntry;
import in.gov.jci.hrms.dto.EmployeeEligibilityResponse;
import in.gov.jci.hrms.dto.GroupVacancyDiagnosticResponse;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.EligibilityReasonCode;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostScaleGroupAssignment;
import in.gov.jci.hrms.entity.RpPromotionRuleSet;
import in.gov.jci.hrms.entity.SanctionedScaleGroup;
import in.gov.jci.hrms.entity.SanctionedScaleGroupGradeScale;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.RpPromotionRuleSetRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupAsOfRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Release 7: Read-only R&P vacancy and promotion eligibility engine.
 *
 * <p><b>Scope:</b> Diagnostics only. This service never creates a promotion transaction,
 * modifies post incumbency, changes payroll, updates seniority, or reserves a vacancy.
 * DPC committee composition, meeting workflow, and sealed-cover processing are out of scope.
 */
@Service
@Transactional(readOnly = true)
public class RpEligibilityService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final SanctionedScaleGroupRepository groupRepository;
    private final SanctionedScaleGroupAsOfRepository asOfRepository;
    private final PostScaleGroupAssignmentRepository assignmentRepository;
    private final PostIncumbencyRepository incumbencyRepository;
    private final RpPromotionRuleSetRepository ruleSetRepository;
    private final GradeScaleMasterRepository gradeScaleRepository;
    private final EmployeeRepository employeeRepository;

    public RpEligibilityService(SanctionedScaleGroupRepository groupRepository,
                                 SanctionedScaleGroupAsOfRepository asOfRepository,
                                 PostScaleGroupAssignmentRepository assignmentRepository,
                                 PostIncumbencyRepository incumbencyRepository,
                                 RpPromotionRuleSetRepository ruleSetRepository,
                                 GradeScaleMasterRepository gradeScaleRepository,
                                 EmployeeRepository employeeRepository) {
        this.groupRepository = groupRepository;
        this.asOfRepository = asOfRepository;
        this.assignmentRepository = assignmentRepository;
        this.incumbencyRepository = incumbencyRepository;
        this.ruleSetRepository = ruleSetRepository;
        this.gradeScaleRepository = gradeScaleRepository;
        this.employeeRepository = employeeRepository;
    }

    // ---------------------------------------------------------------- Vacancy diagnostic

    /**
     * Returns vacancy and capacity breakdown for a sanctioned scale group as-of a business date.
     * Vacant seats = sanctionedCount - occupiedCount (occupied means a post with VacancyStatus.OCCUPIED).
     */
    public GroupVacancyDiagnosticResponse getGroupVacancyDiagnostic(Long groupId, LocalDate asOf) {
        LocalDate date = resolveDate(asOf);
        SanctionedScaleGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroup", groupId));

        int sanctionedCount = asOfRepository.findEffective(groupId, date)
                .map(s -> s.getSanctionedCount())
                .orElse(group.getSanctionedNumber());

        List<PostScaleGroupAssignment> assignments = assignmentRepository.findCurrentForGroup(groupId, date);
        long activePostCount = assignments.stream()
                .filter(a -> a.getPost() != null && a.getPost().isActive())
                .count();
        long occupiedCount = assignments.stream()
                .filter(a -> a.getPost() != null && a.getPost().isActive()
                        && VacancyStatus.OCCUPIED.equals(a.getPost().getVacancyStatus()))
                .count();
        long vacantCount = Math.max(0L, sanctionedCount - occupiedCount);

        // Per-scale breakdown: map by gradeSegment of each active post
        List<SanctionedScaleGroupGradeScale> groupScales = group.getGradeScales();
        // Build a map of scaleCode -> GradeScaleMaster for scales in this group
        Map<String, GradeScaleMaster> scaleByCode = groupScales.stream()
                .collect(Collectors.toMap(
                        gs -> gs.getGradeScale().getScaleCode(),
                        SanctionedScaleGroupGradeScale::getGradeScale,
                        (a, b) -> a));

        List<PostScaleGroupAssignment> activePosts = assignments.stream()
                .filter(a -> a.getPost() != null && a.getPost().isActive())
                .toList();

        List<GroupVacancyDiagnosticResponse.ScaleVacancyEntry> byScale = groupScales.stream()
                .map(gsg -> {
                    GradeScaleMaster gs = gsg.getGradeScale();
                    String code = gs.getScaleCode();
                    long scalePosts = activePosts.stream()
                            .filter(a -> code.equals(a.getPost().getGradeSegment()))
                            .count();
                    long scaleOccupied = activePosts.stream()
                            .filter(a -> code.equals(a.getPost().getGradeSegment())
                                    && VacancyStatus.OCCUPIED.equals(a.getPost().getVacancyStatus()))
                            .count();
                    long scaleVacant = scalePosts - scaleOccupied;
                    return new GroupVacancyDiagnosticResponse.ScaleVacancyEntry(
                            gs.getId(), gs.getScaleCode(), gs.getHierarchyLevel(),
                            scalePosts, scaleOccupied, scaleVacant);
                })
                .toList();

        return new GroupVacancyDiagnosticResponse(
                group.getId(), group.getGroupCode(), group.getTitle(), group.getCadre().name(),
                date, sanctionedCount, activePostCount, occupiedCount, vacantCount, byScale);
    }

    // ---------------------------------------------------------------- Employee eligibility preview

    /**
     * Checks whether a specific employee is eligible for promotion to the target group as-of a date.
     * Pure diagnostic — never creates a promotion or modifies any record.
     */
    public EmployeeEligibilityResponse getEmployeeEligibilityPreview(Long employeeId, Long targetGroupId, LocalDate asOf) {
        LocalDate date = resolveDate(asOf);
        List<EligibilityReasonCode> reasons = new ArrayList<>();

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));

        SanctionedScaleGroup targetGroup = groupRepository.findById(targetGroupId)
                .orElseThrow(() -> new MasterDataNotFoundException("SanctionedScaleGroup", targetGroupId));

        // Step 1: Resolve substantive post
        List<PostIncumbency> active = incumbencyRepository.findByEmployeeIdAndActiveTrue(employeeId).stream()
                .filter(pi -> pi.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                .filter(pi -> !pi.getStartDate().isAfter(date)
                        && (pi.getEndDate() == null || !pi.getEndDate().isBefore(date)))
                .toList();

        if (active.isEmpty()) {
            reasons.add(EligibilityReasonCode.MISSING_POST_FACTS);
            return notEligible(employee, date, null, null, null, null, null, targetGroup, null, reasons);
        }
        if (active.size() > 1) {
            reasons.add(EligibilityReasonCode.AMBIGUOUS_POST_FACTS);
            return notEligible(employee, date, null, null, null, null, null, targetGroup, null, reasons);
        }

        PostIncumbency incumbency = active.get(0);
        Long postId = incumbency.getPost().getId();

        // Step 2: Resolve grade scale from post's gradeSegment
        String gradeSegment = incumbency.getPost().getGradeSegment();
        if (gradeSegment == null || gradeSegment.isBlank()) {
            reasons.add(EligibilityReasonCode.INCOMPLETE_EMPLOYEE_DATA);
            return notEligible(employee, date, postId, null, null, null, null, targetGroup, null, reasons);
        }
        Optional<GradeScaleMaster> feederScaleOpt = gradeScaleRepository.findByScaleCode(gradeSegment);
        if (feederScaleOpt.isEmpty()) {
            reasons.add(EligibilityReasonCode.INCOMPLETE_EMPLOYEE_DATA);
            return notEligible(employee, date, postId, null, null, null, null, targetGroup, null, reasons);
        }
        GradeScaleMaster feederScale = feederScaleOpt.get();

        // Step 3: Resolve feeder group from post-group assignment
        Optional<PostScaleGroupAssignment> assignmentOpt = assignmentRepository.findEffectiveForPost(postId, date);
        if (assignmentOpt.isEmpty()) {
            reasons.add(EligibilityReasonCode.MISSING_POST_FACTS);
            return notEligible(employee, date, postId, null, null, feederScale.getId(), feederScale.getScaleCode(), targetGroup, null, reasons);
        }
        SanctionedScaleGroup feederGroup = assignmentOpt.get().getGroup();

        // Step 4: Cross-cadre check
        if (feederGroup.getCadre() != targetGroup.getCadre()) {
            reasons.add(EligibilityReasonCode.CROSS_CADRE_PATH);
            return notEligible(employee, date, postId, feederGroup, feederScale, targetGroup, null, reasons);
        }

        // Step 5: Find an approved rule for the feeder group's exact scope.
        // Organisation-wide is a distinct scope, never a fallback for a scoped employee.
        Long deptId = feederGroup.getDepartment() != null ? feederGroup.getDepartment().getId() : null;
        Long roId = feederGroup.getRegionalOffice() != null ? feederGroup.getRegionalOffice().getId() : null;
        Long dpcId = feederGroup.getDpc() != null ? feederGroup.getDpc().getId() : null;

        List<RpPromotionRuleSet> scopedRules = ruleSetRepository.findActiveForPath(
                feederGroup.getId(), targetGroupId, deptId, roId, dpcId, date);
        if (scopedRules.isEmpty()) {
            boolean existsInAnotherScope = !ruleSetRepository
                    .findActiveForPathAnyScope(feederGroup.getId(), targetGroupId, date).isEmpty();
            reasons.add(existsInAnotherScope
                    ? EligibilityReasonCode.RULE_WRONG_SCOPE
                    : EligibilityReasonCode.NO_APPROVED_RULE);
            return notEligible(employee, date, postId, feederGroup, feederScale, targetGroup, null, reasons);
        }

        RpPromotionRuleSet rule = scopedRules.get(0);

        // Step 6: Feeder scale must be in rule's feeder scales
        boolean feederScaleInRule = rule.getFeederScales().stream()
                .anyMatch(gs -> gs.getId().equals(feederScale.getId()));
        if (!feederScaleInRule) {
            reasons.add(EligibilityReasonCode.FEEDER_SCALE_NOT_IN_RULE);
        }

        // Step 7: Target scale check — find any permitted target scale (we check what the rule allows,
        // not a specific requested scale, since we're checking general eligibility)
        if (rule.getTargetScales().isEmpty()) {
            reasons.add(EligibilityReasonCode.TARGET_SCALE_NOT_PERMITTED);
        }

        // Step 8: Target capacity
        int sanctionedCount = asOfRepository.findEffective(targetGroupId, date)
                .map(s -> s.getSanctionedCount())
                .orElse(targetGroup.getSanctionedNumber());
        List<PostScaleGroupAssignment> targetAssignments = assignmentRepository.findCurrentForGroup(targetGroupId, date);
        long targetOccupied = targetAssignments.stream()
                .filter(a -> a.getPost() != null && a.getPost().isActive()
                        && VacancyStatus.OCCUPIED.equals(a.getPost().getVacancyStatus()))
                .count();
        long targetVacant = Math.max(0L, sanctionedCount - targetOccupied);

        if (targetVacant == 0) {
            reasons.add(EligibilityReasonCode.NO_TARGET_CAPACITY);
        }

        boolean eligible = reasons.isEmpty();
        if (eligible) {
            reasons.add(EligibilityReasonCode.ELIGIBLE);
        }

        return new EmployeeEligibilityResponse(
                employee.getId(), employee.getEmployeeCode(), date,
                postId, feederGroup.getId(), feederGroup.getGroupCode(),
                feederScale.getId(), feederScale.getScaleCode(),
                targetGroup.getId(), targetGroup.getGroupCode(),
                rule.getId(), rule.getRuleSetCode(),
                eligible, reasons);
    }

    // ---------------------------------------------------------------- Eligible candidate list

    /**
     * Lists all employees in the feeder group of an approved rule, with their eligibility status.
     * Read-only — does not select candidates, create a shortlist, or reserve vacancies.
     */
    public Page<CandidateEligibilityEntry> getEligibleCandidates(Long ruleSetId, LocalDate asOf, Pageable pageable) {
        LocalDate date = resolveDate(asOf);
        RpPromotionRuleSet rule = ruleSetRepository.findById(ruleSetId)
                .orElseThrow(() -> new MasterDataNotFoundException("RpPromotionRuleSet", ruleSetId));

        Long feederGroupId = rule.getFeederGroup().getId();
        Long targetGroupId = rule.getTargetGroup().getId();

        // Get all posts in the feeder group as-of date
        List<PostScaleGroupAssignment> assignments = assignmentRepository.findCurrentForGroup(feederGroupId, date);
        List<Long> postIds = assignments.stream()
                .filter(a -> a.getPost() != null && a.getPost().isActive())
                .map(a -> a.getPost().getId())
                .distinct()
                .toList();

        if (postIds.isEmpty()) {
            return Page.empty(pageable);
        }

        // Get active substantive incumbents
        List<PostIncumbency> incumbencies = incumbencyRepository.findActiveSubstantiveByPostIds(postIds);

        List<CandidateEligibilityEntry> all = incumbencies.stream()
                .map(inc -> {
                    Employee emp = inc.getEmployee();
                    EmployeeEligibilityResponse check = getEmployeeEligibilityPreview(
                            emp.getId(), targetGroupId, date);
                    String name = emp.getFullName() != null ? emp.getFullName() : emp.displayName();
                    return new CandidateEligibilityEntry(
                            emp.getId(), emp.getEmployeeCode(), name,
                            check.eligible(), check.reasons());
                })
                .toList();

        // In-memory pagination
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), all.size());
        List<CandidateEligibilityEntry> page = start >= all.size() ? List.of() : all.subList(start, end);
        return new PageImpl<>(page, pageable, all.size());
    }

    // ---------------------------------------------------------------- Helpers

    private LocalDate resolveDate(LocalDate asOf) {
        return asOf != null ? asOf : LocalDate.now(IST);
    }

    private EmployeeEligibilityResponse notEligible(Employee employee, LocalDate date,
                                                      Long postId,
                                                      SanctionedScaleGroup feederGroup,
                                                      GradeScaleMaster feederScale,
                                                      Long feederScaleId, String feederScaleCode,
                                                      SanctionedScaleGroup targetGroup2,
                                                      RpPromotionRuleSet rule,
                                                      List<EligibilityReasonCode> reasons) {
        return new EmployeeEligibilityResponse(
                employee.getId(), employee.getEmployeeCode(), date,
                postId,
                feederGroup != null ? feederGroup.getId() : null,
                feederGroup != null ? feederGroup.getGroupCode() : null,
                feederScaleId,
                feederScaleCode,
                targetGroup2 != null ? targetGroup2.getId() : null,
                targetGroup2 != null ? targetGroup2.getGroupCode() : null,
                rule != null ? rule.getId() : null,
                rule != null ? rule.getRuleSetCode() : null,
                false, reasons);
    }

    private EmployeeEligibilityResponse notEligible(Employee employee, LocalDate date,
                                                      Long postId,
                                                      SanctionedScaleGroup feederGroup,
                                                      GradeScaleMaster feederScale,
                                                      SanctionedScaleGroup targetGroup,
                                                      RpPromotionRuleSet rule,
                                                      List<EligibilityReasonCode> reasons) {
        return notEligible(employee, date, postId, feederGroup, feederScale,
                feederScale != null ? feederScale.getId() : null,
                feederScale != null ? feederScale.getScaleCode() : null,
                targetGroup, rule, reasons);
    }
}
