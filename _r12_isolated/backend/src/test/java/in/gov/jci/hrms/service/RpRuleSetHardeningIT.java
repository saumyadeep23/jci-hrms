package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.RpPromotionPathPreviewResponse;
import in.gov.jci.hrms.dto.RpRuleSetRequestDto;
import in.gov.jci.hrms.dto.RpRuleSetRequestResponse;
import in.gov.jci.hrms.dto.RpRuleSetResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.RpPromotionMode;
import in.gov.jci.hrms.entity.RpRuleSetRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R6 compliance hardening tests (5 controls).
 * Uses a Testcontainers-isolated database; never touches operational jcihrms.
 *
 * Control 1 – Explicit feeder-grade to target-grade rule (preview validation)
 * Control 2 – Approved-rule-only overlap evaluation (SUBMITTED/RETURNED requests don't block)
 * Control 3 – True effective-dated amendment versioning (predecessor chain, old version closed)
 * Control 4 – Cross-cadre hard block (submit + approval time)
 * Control 5 – DPC/org scope is organisational only (dept-scoped rules tested, no DPC workflow)
 */
@SpringBootTest
@Transactional
class RpRuleSetHardeningIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 100_000) + 50_000);

    @Autowired private RpRuleSetService rpService;
    @Autowired private SanctionedStrengthService strengthService;
    @Autowired private SanctionedScaleGroupRepository groupRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private GradeScaleMaster gsE0;
    private GradeScaleMaster gsE1;
    private GradeScaleMaster gsE2;
    private Department dept;
    private Department secondDept;
    private Designation desig;

    private Long execFeederOnlyE0;
    private Long execTargetOnlyE1;
    private Long staffTargetOnlyE1;     // STAFF cadre — for cross-cadre test
    private Long deptScopedFeederE0;    // department-scoped feeder — for Control 5
    private Long deptScopedTargetE1;    // department-scoped target — for Control 5

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("HD-DEPT" + seq, "Hardening Dept " + seq));
        secondDept = departmentRepository.save(new Department("HD-DEPT-B" + seq, "Hardening Dept B " + seq));
        desig = designationRepository.save(new Designation("HD Officer " + seq));

        List<GradeScaleMaster> grades = gradeScaleRepository.findAll(Sort.by("hierarchyLevel"));
        assertThat(grades).hasSizeGreaterThanOrEqualTo(3);
        gsE0 = grades.get(0);
        gsE1 = grades.get(1);
        gsE2 = grades.get(2);

        execFeederOnlyE0   = createGroup("HD-EXEC-F-" + seq, Cadre.EXECUTIVE, List.of(gsE0.getId()), null);
        execTargetOnlyE1   = createGroup("HD-EXEC-T-" + seq, Cadre.EXECUTIVE, List.of(gsE1.getId()), null);
        staffTargetOnlyE1  = createGroup("HD-STAFF-T-" + seq, Cadre.STAFF,    List.of(gsE1.getId()), null);
        deptScopedFeederE0 = createGroup("HD-DS-F-"   + seq, Cadre.EXECUTIVE, List.of(gsE0.getId()), dept.getId());
        deptScopedTargetE1 = createGroup("HD-DS-T-"   + seq, Cadre.EXECUTIVE, List.of(gsE1.getId()), dept.getId());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Control 1: Explicit feeder-grade to target-grade matching in preview
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void preview_withFeederScaleNotInRule_rejectsFeederScale() {
        RpRuleSetRequestResponse req = submitCreate(
                "HD-C1-FS-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 1, 1), null);
        rpService.approve(req.id(), req.version(), "ok", "checker");

        // Preview with gsE1 as the feeder scale — E1 is NOT in the rule's feeder-scale set (E0 is)
        RpPromotionPathPreviewResponse preview = rpService.preview(
                execFeederOnlyE0, execTargetOnlyE1,
                gsE1.getId(),   // wrong feeder scale
                gsE1.getId(),
                LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isTrue();   // rule path exists for these groups
        assertThat(preview.rejectionReasons()).isNotEmpty();
        assertThat(preview.rejectionReasons().get(0)).containsIgnoringCase("feeder grade scale");
    }

    @Test
    void preview_withMatchingFeederAndTargetScales_permits() {
        RpRuleSetRequestResponse req = submitCreate(
                "HD-C1-OK-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 1, 1), null);
        rpService.approve(req.id(), req.version(), "ok", "checker");

        RpPromotionPathPreviewResponse preview = rpService.preview(
                execFeederOnlyE0, execTargetOnlyE1,
                gsE0.getId(), gsE1.getId(),
                LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isTrue();
        assertThat(preview.targetScalePermitted()).isTrue();
        assertThat(preview.rejectionReasons()).isEmpty();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Control 2: Unapproved requests do NOT block new submissions
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void pendingAmendRequest_doesNotBlockNewCreateForDifferentDateRange() {
        // Approve a rule for 2026
        RpRuleSetRequestResponse req1 = submitCreate(
                "HD-C2-R1-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        rpService.approve(req1.id(), req1.version(), "ok", "checker");

        // SUBMIT (not approve) an amendment — it remains SUBMITTED
        RpRuleSetResponse approvedRule = rpService.searchRuleSets(null, PageRequest.of(0, 50))
                .getContent().stream()
                .filter(r -> r.ruleSetCode().equals("HD-C2-R1-" + SEQ.get()))
                .findFirst().orElseThrow();
        rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.AMEND_RULE,
                approvedRule.id(), null, "Amended title", null,
                null, null, null, null, null, null,
                LocalDate.of(2026, 7, 1), null, null, null, null, null), "maker");

        // A completely new rule for 2027 on the same path can still be submitted
        RpRuleSetRequestResponse req2 = submitCreate(
                "HD-C2-R2-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));
        assertThat(req2.status()).isEqualTo("SUBMITTED");   // pending amend did NOT block this
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Control 3: True effective-dated amendment versioning
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void amendRule_createsNewVersion_withPredecessorLink() {
        RpRuleSetRequestResponse req1 = submitCreate(
                "HD-C3-ORIG-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 1, 1), null);
        rpService.approve(req1.id(), req1.version(), "ok", "checker");

        RpRuleSetResponse original = rpService.searchRuleSets(null, PageRequest.of(0, 50))
                .getContent().stream()
                .filter(r -> r.ruleSetCode().equals("HD-C3-ORIG-" + SEQ.get()))
                .findFirst().orElseThrow();

        RpRuleSetRequestResponse amendReq = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.AMEND_RULE,
                original.id(), null, "Amended Title v2", null,
                null, null, null, null, null, null,
                LocalDate.of(2026, 7, 1), null, null, null, null, null), "maker");
        rpService.approve(amendReq.id(), amendReq.version(), "Amendment approved", "checker");

        // New version must link back to original
        List<RpRuleSetResponse> allRules = rpService.searchRuleSets(null, PageRequest.of(0, 100)).getContent();
        RpRuleSetResponse newVersion = allRules.stream()
                .filter(r -> r.predecessorId() != null && r.predecessorId().equals(original.id()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No new version with predecessorId = " + original.id()));
        assertThat(newVersion.effectiveFrom()).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(newVersion.title()).isEqualTo("Amended Title v2");

        // Old version must be closed
        RpRuleSetResponse oldVersion = rpService.getRuleSetById(original.id());
        assertThat(oldVersion.effectiveTo()).isEqualTo(LocalDate.of(2026, 6, 30));
    }

    @Test
    void amendRule_preservesOldVersionForAsOfDate() {
        RpRuleSetRequestResponse req1 = submitCreate(
                "HD-C3-ASOF-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 1, 1), null);
        rpService.approve(req1.id(), req1.version(), "ok", "checker");

        RpRuleSetResponse original = rpService.searchRuleSets(null, PageRequest.of(0, 50))
                .getContent().stream()
                .filter(r -> r.ruleSetCode().equals("HD-C3-ASOF-" + SEQ.get()))
                .findFirst().orElseThrow();

        RpRuleSetRequestResponse amendReq = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.AMEND_RULE,
                original.id(), null, "Amended v2", null,
                null, null, null, null, null, null,
                LocalDate.of(2026, 7, 1), null, null, null, null, null), "maker");
        rpService.approve(amendReq.id(), amendReq.version(), "ok", "checker");

        // Before amendment: original covers 2026-03-01
        RpPromotionPathPreviewResponse beforeAmend = rpService.preview(
                execFeederOnlyE0, execTargetOnlyE1, null, null, LocalDate.of(2026, 3, 1));
        assertThat(beforeAmend.pathExists()).isTrue();
        assertThat(beforeAmend.ruleSetCode()).isEqualTo("HD-C3-ASOF-" + SEQ.get());

        // After amendment: new version covers 2026-09-01
        RpPromotionPathPreviewResponse afterAmend = rpService.preview(
                execFeederOnlyE0, execTargetOnlyE1, null, null, LocalDate.of(2026, 9, 1));
        assertThat(afterAmend.pathExists()).isTrue();
        assertThat(afterAmend.ruleSetCode()).isNotEqualTo("HD-C3-ASOF-" + SEQ.get());
    }

    @Test
    void amendRule_requiresProposedEffectiveFrom() {
        RpRuleSetRequestResponse req1 = submitCreate(
                "HD-C3-NOFROM-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 1, 1), null);
        rpService.approve(req1.id(), req1.version(), "ok", "checker");

        RpRuleSetResponse original = rpService.searchRuleSets(null, PageRequest.of(0, 50))
                .getContent().stream()
                .filter(r -> r.ruleSetCode().equals("HD-C3-NOFROM-" + SEQ.get()))
                .findFirst().orElseThrow();

        assertThatThrownBy(() -> rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.AMEND_RULE,
                original.id(), null, "No date", null,
                null, null, null, null, null, null,
                null,   // proposedEffectiveFrom = null → must be rejected
                null, null, null, null, null), "maker"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("proposedEffectiveFrom");
    }

    @Test
    void amendRule_requiresEffectiveFromStrictlyAfterOriginal() {
        RpRuleSetRequestResponse req1 = submitCreate(
                "HD-C3-EARLY-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 6, 1), null);
        rpService.approve(req1.id(), req1.version(), "ok", "checker");

        RpRuleSetResponse original = rpService.searchRuleSets(null, PageRequest.of(0, 50))
                .getContent().stream()
                .filter(r -> r.ruleSetCode().equals("HD-C3-EARLY-" + SEQ.get()))
                .findFirst().orElseThrow();

        // Same day as original effectiveFrom — NOT strictly after → must be rejected
        assertThatThrownBy(() -> rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.AMEND_RULE,
                original.id(), null, "Same day", null,
                null, null, null, null, null, null,
                LocalDate.of(2026, 6, 1),
                null, null, null, null, null), "maker"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("strictly after");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Control 4: Cross-cadre hard block
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void createRule_withDifferentCadreGroups_isRejectedAtSubmit() {
        // execFeederOnlyE0 = EXECUTIVE; staffTargetOnlyE1 = STAFF → cross-cadre
        assertThatThrownBy(() -> submitCreate(
                "HD-C4-CC-" + SEQ.get(), execFeederOnlyE0, staffTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 1, 1), null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContainingAll("cadre", "EXECUTIVE", "STAFF");
    }

    @Test
    void createRule_withSameCadreGroups_isAccepted() {
        RpRuleSetRequestResponse req = submitCreate(
                "HD-C4-OK-" + SEQ.get(), execFeederOnlyE0, execTargetOnlyE1,
                List.of(gsE0.getId()), List.of(gsE1.getId()), LocalDate.of(2026, 1, 1), null);
        assertThat(req.status()).isEqualTo("SUBMITTED");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Control 5: Organisational scope (department-scoped groups) — no DPC workflow
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void deptScoped_approvedRule_appearsInPreview_forThoseGroups() {
        RpRuleSetRequestResponse req = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                "HD-C5-RULE-" + SEQ.get(), "Dept Scoped Rule " + SEQ.get(), Cadre.EXECUTIVE,
                dept.getId(), null, null,
                deptScopedFeederE0, deptScopedTargetE1, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 1, 1), null, "ORD/DEPT/2026/001", null,
                List.of(gsE0.getId()), List.of(gsE1.getId())), "dept_maker");
        rpService.approve(req.id(), req.version(), "ok", "dept_checker");

        RpPromotionPathPreviewResponse preview = rpService.preview(
                deptScopedFeederE0, deptScopedTargetE1,
                gsE0.getId(), gsE1.getId(), dept.getId(), null, null, LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isTrue();
        assertThat(preview.ruleSetCode()).isEqualTo("HD-C5-RULE-" + SEQ.get());
    }

    @Test
    void deptScoped_overlap_isPreventedByExcludeConstraint() {
        // First rule: open-ended from 2026-01-01
        RpRuleSetRequestResponse req1 = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                "HD-C5-OVL1-" + SEQ.get(), "Overlap Rule 1", Cadre.EXECUTIVE,
                dept.getId(), null, null,
                deptScopedFeederE0, deptScopedTargetE1, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 1, 1), null, "ORD/DEPT/001", null,
                List.of(gsE0.getId()), List.of(gsE1.getId())), "maker");
        rpService.approve(req1.id(), req1.version(), "ok", "checker");

        // Second rule: overlapping date range → EXCLUDE constraint must reject at approval
        RpRuleSetRequestResponse req2 = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                "HD-C5-OVL2-" + SEQ.get(), "Overlap Rule 2", Cadre.EXECUTIVE,
                dept.getId(), null, null,
                deptScopedFeederE0, deptScopedTargetE1, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 6, 1), null, "ORD/DEPT/002", null,
                List.of(gsE0.getId()), List.of(gsE1.getId())), "maker2");

        assertThatThrownBy(() -> rpService.approve(req2.id(), req2.version(), "ok", "checker"))
                .isInstanceOf(Exception.class);
    }

    @Test
    void samePath_inDifferentDepartmentScopes_mayBeApprovedAndPreviewedIndependently() {
        String firstCode = "HD-C5-SCOPE-A-" + SEQ.get();
        RpRuleSetRequestResponse first = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                firstCode, "Department A Rule", Cadre.EXECUTIVE,
                dept.getId(), null, null,
                deptScopedFeederE0, deptScopedTargetE1, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 1, 1), null, "ORD/SCOPE/A", null,
                List.of(gsE0.getId()), List.of(gsE1.getId())), "maker_a");
        rpService.approve(first.id(), first.version(), "ok", "checker_a");

        String secondCode = "HD-C5-SCOPE-B-" + SEQ.get();
        RpRuleSetRequestResponse second = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                secondCode, "Department B Rule", Cadre.EXECUTIVE,
                secondDept.getId(), null, null,
                deptScopedFeederE0, deptScopedTargetE1, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 1, 1), null, "ORD/SCOPE/B", null,
                List.of(gsE0.getId()), List.of(gsE1.getId())), "maker_b");
        rpService.approve(second.id(), second.version(), "ok", "checker_b");

        assertThat(rpService.preview(deptScopedFeederE0, deptScopedTargetE1,
                gsE0.getId(), gsE1.getId(), dept.getId(), null, null,
                LocalDate.of(2026, 6, 1)).ruleSetCode()).isEqualTo(firstCode);
        assertThat(rpService.preview(deptScopedFeederE0, deptScopedTargetE1,
                gsE0.getId(), gsE1.getId(), secondDept.getId(), null, null,
                LocalDate.of(2026, 6, 1)).ruleSetCode()).isEqualTo(secondCode);
        // No scope is organisation-wide only, and an unrelated scope must fail closed.
        assertThat(rpService.preview(deptScopedFeederE0, deptScopedTargetE1,
                gsE0.getId(), gsE1.getId(), LocalDate.of(2026, 6, 1)).pathExists()).isFalse();
        assertThat(rpService.preview(deptScopedFeederE0, deptScopedTargetE1,
                gsE0.getId(), gsE1.getId(), 999_999L, null, null,
                LocalDate.of(2026, 6, 1)).pathExists()).isFalse();
    }

    @Test
    void deptScoped_rule_respectsEffectiveDateBoundary() {
        RpRuleSetRequestResponse req = rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE, null,
                "HD-C5-BOUND-" + SEQ.get(), "Bounded Rule", Cadre.EXECUTIVE,
                dept.getId(), null, null,
                deptScopedFeederE0, deptScopedTargetE1, RpPromotionMode.CROSS_GROUP,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "ORD/DEPT/003", null,
                List.of(gsE0.getId()), List.of(gsE1.getId())), "maker");
        rpService.approve(req.id(), req.version(), "ok", "checker");

        // Within the valid range
        assertThat(rpService.preview(deptScopedFeederE0, deptScopedTargetE1,
                null, null, dept.getId(), null, null, LocalDate.of(2026, 6, 1)).pathExists()).isTrue();
        // After the rule's effectiveTo
        assertThat(rpService.preview(deptScopedFeederE0, deptScopedTargetE1,
                null, null, dept.getId(), null, null, LocalDate.of(2027, 1, 1)).pathExists()).isFalse();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private Long createGroup(String code, Cadre cadre, List<Long> scaleIds, Long deptId) {
        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP,
                code, "Group " + code, cadre,
                deptId, null, null,
                5, LocalDate.of(2026, 1, 1), "ORD/HD/001", null,
                scaleIds,
                List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(desig.getId(), scaleIds.get(0))),
                null);
        SanctionedStrengthRequestResponse req = strengthService.submit(dto, "hd_maker");
        strengthService.approve(req.id(), req.version(), "ok", "hd_checker");
        return groupRepository.findByGroupCode(code).orElseThrow().getId();
    }

    private RpRuleSetRequestResponse submitCreate(
            String code, Long feederGroupId, Long targetGroupId,
            List<Long> feederScaleIds, List<Long> targetScaleIds,
            LocalDate effectiveFrom, LocalDate effectiveTo) {
        return rpService.submit(new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE,
                null, code, "Rule " + code, Cadre.EXECUTIVE,
                null, null, null,
                feederGroupId, targetGroupId, RpPromotionMode.CROSS_GROUP,
                effectiveFrom, effectiveTo, "ORD/RP/2026/001", null,
                feederScaleIds, targetScaleIds), "hd_maker");
    }
}
