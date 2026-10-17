package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CandidateEligibilityEntry;
import in.gov.jci.hrms.dto.EmployeeEligibilityResponse;
import in.gov.jci.hrms.dto.GroupVacancyDiagnosticResponse;
import in.gov.jci.hrms.dto.RpRuleSetRequestDto;
import in.gov.jci.hrms.dto.RpRuleSetRequestResponse;
import in.gov.jci.hrms.dto.RpRuleSetResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.EligibilityReasonCode;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostScaleGroupAssignment;
import in.gov.jci.hrms.entity.RpPromotionMode;
import in.gov.jci.hrms.entity.RpRuleSetRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedScaleGroup;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Release 7: R&P Vacancy and Eligibility Engine integration tests.
 * Uses Testcontainers isolated DB — never touches operational jcihrms.
 * All APIs are read-only diagnostics; no promotion is created.
 */
@SpringBootTest
@Transactional
class RpEligibilityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 100_000) + 200_000);

    @Autowired private RpEligibilityService eligibilityService;
    @Autowired private RpRuleSetService rpService;
    @Autowired private SanctionedStrengthService strengthService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private PostIncumbencyRepository incumbencyRepository;
    @Autowired private PostScaleGroupAssignmentRepository assignmentRepository;
    @Autowired private SanctionedScaleGroupRepository groupRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private GradeScaleMaster gsE0;
    private GradeScaleMaster gsE1;
    private Department dept;
    private Designation desig;
    private Long feederGroupId;
    private Long targetGroupId;
    private Long staffGroupId;
    private Long approvedRuleSetId;
    private static final LocalDate AS_OF = LocalDate.of(2026, 6, 1);

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("EL-DEPT" + seq, "Eligibility Dept " + seq));
        desig = designationRepository.save(new Designation("EL Officer " + seq));

        List<GradeScaleMaster> grades = gradeScaleRepository.findAll(Sort.by("hierarchyLevel"));
        assertThat(grades).hasSizeGreaterThanOrEqualTo(3);
        gsE0 = grades.get(0);
        gsE1 = grades.get(1);

        feederGroupId = createApprovedGroup("EL-FEEDER-" + seq, Cadre.EXECUTIVE, List.of(gsE0.getId()), 5);
        targetGroupId = createApprovedGroup("EL-TARGET-" + seq, Cadre.EXECUTIVE, List.of(gsE1.getId()), 3);
        staffGroupId = createApprovedGroup("EL-STAFF-" + seq, Cadre.STAFF, List.of(gsE1.getId()), 2);

        approvedRuleSetId = createApprovedRule("EL-RULE-" + seq,
                feederGroupId, targetGroupId,
                List.of(gsE0.getId()), List.of(gsE1.getId()));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Vacancy Diagnostic
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void vacancyDiagnostic_noPostsAssigned_showsAllVacant() {
        GroupVacancyDiagnosticResponse resp =
                eligibilityService.getGroupVacancyDiagnostic(targetGroupId, AS_OF);

        assertThat(resp.groupId()).isEqualTo(targetGroupId);
        assertThat(resp.sanctionedCount()).isEqualTo(3);
        assertThat(resp.activePostCount()).isEqualTo(0L);
        assertThat(resp.occupiedCount()).isEqualTo(0L);
        assertThat(resp.vacantCount()).isEqualTo(3L);
    }

    @Test
    void vacancyDiagnostic_withOccupiedPost_showsCorrectCounts() {
        SanctionedScaleGroup group = groupRepository.findById(targetGroupId).orElseThrow();
        PostMaster post = savePost("EL-POST-T1-" + SEQ.get(), gsE1.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, group, LocalDate.of(2026, 1, 1), "test", null));

        GroupVacancyDiagnosticResponse resp =
                eligibilityService.getGroupVacancyDiagnostic(targetGroupId, AS_OF);

        assertThat(resp.activePostCount()).isEqualTo(1L);
        assertThat(resp.occupiedCount()).isEqualTo(1L);
        assertThat(resp.vacantCount()).isEqualTo(2L);
        assertThat(resp.byScale()).isNotEmpty();
    }

    @Test
    void vacancyDiagnostic_unknownGroup_throwsNotFound() {
        assertThatThrownBy(() -> eligibilityService.getGroupVacancyDiagnostic(Long.MAX_VALUE, null))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Employee Eligibility: ELIGIBLE
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void employeeWithCorrectPathAndVacancy_isEligible() {
        SanctionedScaleGroup feederGroup = groupRepository.findById(feederGroupId).orElseThrow();
        Employee emp = saveEmployee("EL-EMP-OK-" + SEQ.incrementAndGet());
        PostMaster post = savePost("EL-POST-F1-" + SEQ.get(), gsE0.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, feederGroup, LocalDate.of(2026, 1, 1), "test", null));
        incumbencyRepository.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2026, 1, 1)));

        EmployeeEligibilityResponse resp =
                eligibilityService.getEmployeeEligibilityPreview(emp.getId(), targetGroupId, AS_OF);

        assertThat(resp.eligible()).isTrue();
        assertThat(resp.reasons()).containsExactly(EligibilityReasonCode.ELIGIBLE);
        assertThat(resp.matchedRuleSetId()).isEqualTo(approvedRuleSetId);
        assertThat(resp.feederGroupId()).isEqualTo(feederGroupId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Employee Eligibility: NOT_ELIGIBLE
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void employeeWithWrongFeederScale_notEligible_feederScaleNotInRule() {
        SanctionedScaleGroup feederGroup = groupRepository.findById(feederGroupId).orElseThrow();
        Employee emp = saveEmployee("EL-EMP-FS-" + SEQ.incrementAndGet());
        // Post gradeSegment = E1, but rule only permits E0 as feeder scale
        PostMaster post = savePost("EL-POST-F2-" + SEQ.get(), gsE1.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, feederGroup, LocalDate.of(2026, 1, 1), "test", null));
        incumbencyRepository.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2026, 1, 1)));

        EmployeeEligibilityResponse resp =
                eligibilityService.getEmployeeEligibilityPreview(emp.getId(), targetGroupId, AS_OF);

        assertThat(resp.eligible()).isFalse();
        assertThat(resp.reasons()).contains(EligibilityReasonCode.FEEDER_SCALE_NOT_IN_RULE);
    }

    @Test
    void employeeWithNoSubstantivePost_notEligible_missingPostFacts() {
        Employee emp = saveEmployee("EL-EMP-NP-" + SEQ.incrementAndGet());

        EmployeeEligibilityResponse resp =
                eligibilityService.getEmployeeEligibilityPreview(emp.getId(), targetGroupId, AS_OF);

        assertThat(resp.eligible()).isFalse();
        assertThat(resp.reasons()).contains(EligibilityReasonCode.MISSING_POST_FACTS);
    }

    @Test
    void employeeWithFullTargetOccupancy_notEligible_noTargetCapacity() {
        SanctionedScaleGroup feederGroup = groupRepository.findById(feederGroupId).orElseThrow();
        SanctionedScaleGroup targetGroup = groupRepository.findById(targetGroupId).orElseThrow();

        // Occupy all 3 sanctioned target seats
        for (int i = 1; i <= 3; i++) {
            PostMaster tp = savePost("EL-POST-TC" + i + "-" + SEQ.incrementAndGet(),
                    gsE1.getScaleCode(), VacancyStatus.OCCUPIED);
            assignmentRepository.save(new PostScaleGroupAssignment(tp, targetGroup, LocalDate.of(2026, 1, 1), "test", null));
        }

        Employee emp = saveEmployee("EL-EMP-CAP-" + SEQ.incrementAndGet());
        PostMaster post = savePost("EL-POST-FC-" + SEQ.get(), gsE0.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, feederGroup, LocalDate.of(2026, 1, 1), "test", null));
        incumbencyRepository.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2026, 1, 1)));

        EmployeeEligibilityResponse resp =
                eligibilityService.getEmployeeEligibilityPreview(emp.getId(), targetGroupId, AS_OF);

        assertThat(resp.eligible()).isFalse();
        assertThat(resp.reasons()).contains(EligibilityReasonCode.NO_TARGET_CAPACITY);
    }

    @Test
    void employeeWithNoApprovedRule_notEligible_noApprovedRule() {
        int seq = SEQ.incrementAndGet();
        Long noRuleFeeder = createApprovedGroup("EL-NR-F-" + seq, Cadre.EXECUTIVE, List.of(gsE0.getId()), 5);
        Long noRuleTarget = createApprovedGroup("EL-NR-T-" + seq, Cadre.EXECUTIVE, List.of(gsE1.getId()), 3);

        SanctionedScaleGroup feederGroup = groupRepository.findById(noRuleFeeder).orElseThrow();
        Employee emp = saveEmployee("EL-EMP-NR-" + seq);
        PostMaster post = savePost("EL-POST-NR-" + seq, gsE0.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, feederGroup, LocalDate.of(2026, 1, 1), "test", null));
        incumbencyRepository.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2026, 1, 1)));

        EmployeeEligibilityResponse resp =
                eligibilityService.getEmployeeEligibilityPreview(emp.getId(), noRuleTarget, AS_OF);

        assertThat(resp.eligible()).isFalse();
        assertThat(resp.reasons()).contains(EligibilityReasonCode.NO_APPROVED_RULE);
    }

    @Test
    void employeeDoesNotFallBackToRuleInAnotherScope() {
        int seq = SEQ.incrementAndGet();
        Long scopedFeederGroupId = createApprovedGroup("EL-SCOPE-F-" + seq,
                Cadre.EXECUTIVE, List.of(gsE0.getId()), 5);
        Long scopedTargetGroupId = createApprovedGroup("EL-SCOPE-T-" + seq,
                Cadre.EXECUTIVE, List.of(gsE1.getId()), 3);
        RpRuleSetRequestResponse scoped = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                "EL-SCOPED-" + seq, "Department-only rule", Cadre.EXECUTIVE,
                dept.getId(), null, null,
                scopedFeederGroupId, scopedTargetGroupId, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 1, 1), null, "ORD/EL/SCOPE", null,
                List.of(gsE0.getId()), List.of(gsE1.getId())), "scope_maker");
        rpService.approve(scoped.id(), scoped.version(), "ok", "scope_checker");

        SanctionedScaleGroup feederGroup = groupRepository.findById(scopedFeederGroupId).orElseThrow();
        Employee emp = saveEmployee("EL-EMP-SCOPE-" + SEQ.incrementAndGet());
        PostMaster post = savePost("EL-POST-SCOPE-" + SEQ.get(), gsE0.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, feederGroup, LocalDate.of(2026, 1, 1), "test", null));
        incumbencyRepository.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2026, 1, 1)));

        EmployeeEligibilityResponse response = eligibilityService.getEmployeeEligibilityPreview(emp.getId(), scopedTargetGroupId, AS_OF);

        assertThat(response.eligible()).isFalse();
        assertThat(response.reasons()).contains(EligibilityReasonCode.RULE_WRONG_SCOPE);
    }

    @Test
    void crossCadrePath_notEligible_crossCadreReason() {
        SanctionedScaleGroup feederGroup = groupRepository.findById(feederGroupId).orElseThrow();
        Employee emp = saveEmployee("EL-EMP-CC-" + SEQ.incrementAndGet());
        PostMaster post = savePost("EL-POST-CC-" + SEQ.get(), gsE0.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, feederGroup, LocalDate.of(2026, 1, 1), "test", null));
        incumbencyRepository.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2026, 1, 1)));

        // staffGroupId is STAFF cadre; feeder group is EXECUTIVE
        EmployeeEligibilityResponse resp =
                eligibilityService.getEmployeeEligibilityPreview(emp.getId(), staffGroupId, AS_OF);

        assertThat(resp.eligible()).isFalse();
        assertThat(resp.reasons()).contains(EligibilityReasonCode.CROSS_CADRE_PATH);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Eligible Candidates List
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void eligibleCandidates_returnsIncumbentsOfFeederGroup() {
        SanctionedScaleGroup feederGroup = groupRepository.findById(feederGroupId).orElseThrow();
        Employee emp = saveEmployee("EL-EMP-C1-" + SEQ.incrementAndGet());
        PostMaster post = savePost("EL-POST-C1-" + SEQ.get(), gsE0.getScaleCode(), VacancyStatus.OCCUPIED);
        assignmentRepository.save(new PostScaleGroupAssignment(post, feederGroup, LocalDate.of(2026, 1, 1), "test", null));
        incumbencyRepository.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2026, 1, 1)));

        Page<CandidateEligibilityEntry> page = eligibilityService.getEligibleCandidates(
                approvedRuleSetId, AS_OF, PageRequest.of(0, 20));

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).employeeCode()).isEqualTo(emp.getEmployeeCode());
        assertThat(page.getContent().get(0).eligible()).isTrue();
    }

    @Test
    void eligibleCandidates_noPostsInFeederGroup_returnsEmpty() {
        Page<CandidateEligibilityEntry> page = eligibilityService.getEligibleCandidates(
                approvedRuleSetId, AS_OF, PageRequest.of(0, 20));

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isEqualTo(0);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private Long createApprovedGroup(String code, Cadre cadre, List<Long> scaleIds, int sanctioned) {
        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP,
                code, "Group " + code, cadre,
                null, null, null,
                sanctioned, LocalDate.of(2026, 1, 1), "ORD/EL/001", null,
                scaleIds,
                List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(desig.getId(), scaleIds.get(0))),
                null);
        SanctionedStrengthRequestResponse req = strengthService.submit(dto, "el_maker");
        strengthService.approve(req.id(), req.version(), "ok", "el_checker");
        return groupRepository.findByGroupCode(code).orElseThrow().getId();
    }

    private Long createApprovedRule(String code, Long feederGrpId, Long targetGrpId,
                                     List<Long> feederScaleIds, List<Long> targetScaleIds) {
        RpRuleSetRequestResponse req = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                code, "Rule " + code, Cadre.EXECUTIVE,
                null, null, null,
                feederGrpId, targetGrpId, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 1, 1), null, "ORD/EL/RULE/001", null,
                feederScaleIds, targetScaleIds), "el_maker");
        rpService.approve(req.id(), req.version(), "ok", "el_checker");
        // Find the created rule by code (CREATE_RULE approval doesn't set targetRuleSetId on the request)
        RpRuleSetResponse created = rpService.searchRuleSets(null, PageRequest.of(0, 200))
                .getContent().stream()
                .filter(r -> r.ruleSetCode().equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Rule not found after approval: " + code));
        return created.id();
    }

    private Employee saveEmployee(String code) {
        int salt = SEQ.incrementAndGet();
        return employeeRepository.save(new Employee(
                code, "Test", "Emp" + salt, code + "@test.example",
                LocalDate.of(2026, 1, 1), dept, desig));
    }

    private PostMaster savePost(String code, String gradeSegment, VacancyStatus vacancyStatus) {
        PostMaster post = new PostMaster(code, "Post " + code, dept, desig, true);
        post.setGradeSegment(gradeSegment);
        post.setVacancyStatus(vacancyStatus);
        return postMasterRepository.save(post);
    }
}
