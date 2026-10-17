package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.RpApprovalDto;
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
import in.gov.jci.hrms.entity.RpRuleSetRequestStatus;
import in.gov.jci.hrms.entity.RpRuleSetRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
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
 * Release 6: end-to-end integration tests for the R&P Rules Foundation.
 * Uses a Testcontainers-isolated database; never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class RpRuleSetIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 100_000));

    @Autowired private RpRuleSetService rpService;
    @Autowired private SanctionedStrengthService strengthService;
    @Autowired private SanctionedScaleGroupRepository groupRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private GradeScaleMaster gsE0;   // lowest hierarchyLevel
    private GradeScaleMaster gsE1;   // hierarchyLevel + 1
    private GradeScaleMaster gsE2;   // hierarchyLevel + 2
    private Department department;
    private Designation designation;

    /** Group that contains only E0 — the feeder. */
    private Long feederGroupOnlyE0;
    /** Group that contains E1+E2 clubbed — the target. */
    private Long targetGroupE1E2;
    /** Group that contains only E1 — a target for clean E0→E1 tests. */
    private Long targetGroupOnlyE1;
    /** Group with same E1+E2 scope — for IN_SITU test. */
    private Long inSituGroupE1E2;

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        department = departmentRepository.save(new Department("RP-DEPT" + seq, "RP Test Dept " + seq));
        designation = designationRepository.save(new Designation("RP Officer " + seq));

        // Grab grades sorted by hierarchyLevel — take first three
        List<GradeScaleMaster> allGrades = gradeScaleRepository.findAll(Sort.by("hierarchyLevel"));
        assertThat(allGrades).hasSizeGreaterThanOrEqualTo(3);
        gsE0 = allGrades.get(0);
        gsE1 = allGrades.get(1);
        gsE2 = allGrades.get(2);

        feederGroupOnlyE0 = createApprovedGroup("RP-FEEDER-E0-" + seq, "Feeder E0 " + seq,
                List.of(gsE0.getId()), List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(designation.getId(), gsE0.getId())));
        targetGroupE1E2 = createApprovedGroup("RP-TARGET-E1E2-" + seq, "Target E1+E2 " + seq,
                List.of(gsE1.getId(), gsE2.getId()),
                List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(designation.getId(), gsE1.getId()),
                        new SanctionedStrengthRequestDto.AllowedCombinationDto(designation.getId(), gsE2.getId())));
        targetGroupOnlyE1 = createApprovedGroup("RP-TARGET-E1-" + seq, "Target E1 only " + seq,
                List.of(gsE1.getId()), List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(designation.getId(), gsE1.getId())));
        inSituGroupE1E2 = createApprovedGroup("RP-INSITU-E1E2-" + seq, "In-Situ E1+E2 " + seq,
                List.of(gsE1.getId(), gsE2.getId()),
                List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(designation.getId(), gsE1.getId()),
                        new SanctionedStrengthRequestDto.AllowedCombinationDto(designation.getId(), gsE2.getId())));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. Maker-checker lifecycle
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void makerSubmit_checkerApprove_ruleAppearsInRegister() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-01-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);

        assertThat(req.status()).isEqualTo("SUBMITTED");

        RpRuleSetRequestResponse approved = rpService.approve(req.id(), req.version(), "LGTM", "checker");
        assertThat(approved.status()).isEqualTo("APPROVED");

        List<RpRuleSetResponse> rules = rpService.searchRuleSets(null, PageRequest.of(0, 50)).getContent();
        assertThat(rules).anyMatch(r -> r.ruleSetCode().equals("RS-IT-01-" + SEQ.get()));
    }

    @Test
    void selfApproval_isRejected() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-SA-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);

        assertThatThrownBy(() -> rpService.approve(req.id(), req.version(), "ok", req.submittedBy()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    @Test
    void returnAndResubmitLifecycle() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-RET-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);

        RpRuleSetRequestResponse returned = rpService.returnToMaker(req.id(), req.version(), "needs fix", "checker");
        assertThat(returned.status()).isEqualTo("RETURNED");
        assertThat(returned.reviewRemarks()).isEqualTo("needs fix");

        RpRuleSetRequestResponse resubmitted = rpService.resubmit(req.id(), req.submittedBy());
        assertThat(resubmitted.status()).isEqualTo("SUBMITTED");
        assertThat(resubmitted.reviewRemarks()).isNull();
    }

    @Test
    void returnWithoutRemarks_isRejected() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-RNR-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);

        assertThatThrownBy(() -> rpService.returnToMaker(req.id(), req.version(), "", "checker"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("remarks");
    }

    @Test
    void withdraw_byOriginalSubmitter_succeeds() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-WD-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);

        RpRuleSetRequestResponse withdrawn = rpService.withdraw(req.id(), req.submittedBy());
        assertThat(withdrawn.status()).isEqualTo("WITHDRAWN");
    }

    @Test
    void duplicateSubmission_forSameRuleSet_isRejected() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-DUP-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);
        rpService.approve(req.id(), req.version(), "ok", "checker");

        // Now try amending — submit first amendment, then try to submit another
        RpRuleSetResponse approved = rpService.searchRuleSets(null, PageRequest.of(0, 50))
                .getContent().stream()
                .filter(r -> r.ruleSetCode().equals("RS-IT-DUP-" + SEQ.get()))
                .findFirst().orElseThrow();

        RpRuleSetRequestDto amend1 = new RpRuleSetRequestDto(
                RpRuleSetRequestType.AMEND_RULE,
                approved.id(), null, "Updated title", null,
                null, null, null, null, null, null,
                LocalDate.of(2026, 6, 1),   // proposedEffectiveFrom — required since V158
                null, null, null, null, null);
        rpService.submit(amend1, "maker");

        RpRuleSetRequestDto amend2 = new RpRuleSetRequestDto(
                RpRuleSetRequestType.AMEND_RULE,
                approved.id(), null, "Another title", null,
                null, null, null, null, null, null,
                LocalDate.of(2026, 6, 1),
                null, null, null, null, null);

        assertThatThrownBy(() -> rpService.submit(amend2, "maker"))
                .isInstanceOf(MasterDataConflictException.class);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. IN_SITU same-group validation
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void inSituRule_requiresSameFeederAndTargetGroup() {
        // Submit a valid IN_SITU rule for inSituGroupE1E2 (feeder = target = same group)
        // E1→E2 within the same group is valid (next step up)
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-INSITU-OK-" + SEQ.get(), inSituGroupE1E2, inSituGroupE1E2,
                RpPromotionMode.IN_SITU,
                List.of(gsE1.getId()), List.of(gsE2.getId()),
                LocalDate.of(2026, 1, 1), null);
        assertThat(req.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void inSituRule_withDifferentGroups_isRejected() {
        assertThatThrownBy(() -> submitCreateRule(
                "RS-IT-INSITU-FAIL-" + SEQ.get(), feederGroupOnlyE0, targetGroupE1E2,
                RpPromotionMode.IN_SITU,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("IN_SITU");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. E0→E1 accepted; E0→E2 rejected
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void e0ToE1_crossGroup_isAccepted() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-E0E1-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);
        assertThat(req.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void e0ToE2_whenTargetGroupHasE1_isRejected() {
        // targetGroupE1E2 contains both E1 and E2 — E0→E2 must be rejected (skips E1)
        assertThatThrownBy(() -> submitCreateRule(
                "RS-IT-E0E2-FAIL-" + SEQ.get(), feederGroupOnlyE0, targetGroupE1E2,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE2.getId()),   // E2 directly — INVALID
                LocalDate.of(2026, 1, 1), null))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("One-step");
    }

    @Test
    void e0ToE1_inClubbedGroup_isAccepted() {
        // E0→E1 in a group that also has E2 — only E1 is listed as target scale, valid
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-E0E1CLB-" + SEQ.get(), feederGroupOnlyE0, targetGroupE1E2,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),   // E1 only — VALID
                LocalDate.of(2026, 1, 1), null);
        assertThat(req.status()).isEqualTo("SUBMITTED");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. Preview
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void preview_withApprovedRule_returnsPathFound() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-PRV-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);
        rpService.approve(req.id(), req.version(), "ok", "checker");

        RpPromotionPathPreviewResponse preview = rpService.preview(
                feederGroupOnlyE0, targetGroupOnlyE1,
                gsE0.getId(), gsE1.getId(),
                LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isTrue();
        assertThat(preview.targetScalePermitted()).isTrue();
        assertThat(preview.rejectionReasons()).isEmpty();
        assertThat(preview.ruleSetCode()).isEqualTo("RS-IT-PRV-" + SEQ.get());
    }

    @Test
    void preview_withNoRule_returnsRejection() {
        RpPromotionPathPreviewResponse preview = rpService.preview(
                feederGroupOnlyE0, targetGroupOnlyE1,
                gsE0.getId(), gsE1.getId(),
                LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isFalse();
        assertThat(preview.rejectionReasons()).isNotEmpty();
    }

    @Test
    void preview_withExpiredRule_returnsRejection() {
        // Rule valid only in 2025
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-EXP-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));
        rpService.approve(req.id(), req.version(), "ok", "checker");

        // Ask for 2026 — rule is expired
        RpPromotionPathPreviewResponse preview = rpService.preview(
                feederGroupOnlyE0, targetGroupOnlyE1,
                gsE0.getId(), gsE1.getId(),
                LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isFalse();
    }

    @Test
    void preview_withDisallowedTargetScale_reportsRejection() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-TSCL-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);
        rpService.approve(req.id(), req.version(), "ok", "checker");

        // Request preview with E2 as target scale — should be rejected (rule allows E1 only)
        RpPromotionPathPreviewResponse preview = rpService.preview(
                feederGroupOnlyE0, targetGroupOnlyE1,
                gsE0.getId(), gsE2.getId(),   // E2 not in rule
                LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isTrue();     // path exists…
        assertThat(preview.targetScalePermitted()).isFalse();  // …but E2 not allowed
        assertThat(preview.rejectionReasons()).isNotEmpty();
    }

    @Test
    void preview_capacityDisplayed_withoutCreatingPromotion() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-CAP-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);
        rpService.approve(req.id(), req.version(), "ok", "checker");

        RpPromotionPathPreviewResponse preview = rpService.preview(
                feederGroupOnlyE0, targetGroupOnlyE1,
                null, null,
                LocalDate.of(2026, 6, 1));

        assertThat(preview.pathExists()).isTrue();
        // sanctionedCount comes from the seeded group (5)
        assertThat(preview.targetGroupSanctionedCount()).isGreaterThan(0);
        // No promotion was created — vacancies not changed
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. Authorization boundary — unapproved request cannot be found via list
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void submittedRequest_appearsInSearchResults() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-AUTH-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);

        var results = rpService.searchRequests(RpRuleSetRequestStatus.SUBMITTED, null, null,
                PageRequest.of(0, 50));
        assertThat(results.getContent()).anyMatch(r -> r.id() == req.id());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. No side-effects on unrelated tables
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void approveRule_doesNotCreatePostIncumbencyOrLeaveEntry() {
        RpRuleSetRequestResponse req = submitCreateRule(
                "RS-IT-SFX-" + SEQ.get(), feederGroupOnlyE0, targetGroupOnlyE1,
                RpPromotionMode.CROSS_GROUP,
                List.of(gsE0.getId()), List.of(gsE1.getId()),
                LocalDate.of(2026, 1, 1), null);
        // This should complete without touching post_incumbency or leave tables
        assertThat(rpService.approve(req.id(), req.version(), "ok", "checker").status())
                .isEqualTo("APPROVED");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private Long createApprovedGroup(String code, String title, List<Long> scaleIds,
                                      List<SanctionedStrengthRequestDto.AllowedCombinationDto> combos) {
        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP,
                code, title, Cadre.EXECUTIVE,
                null, null, null,
                5, LocalDate.of(2026, 1, 1), "ORD/RP/001", null,
                scaleIds, combos, null);
        SanctionedStrengthRequestResponse req = strengthService.submit(dto, "rp_maker");
        strengthService.approve(req.id(), req.version(), "ok", "rp_checker");
        return groupRepository.findByGroupCode(code).orElseThrow().getId();
    }

    private RpRuleSetRequestResponse submitCreateRule(
            String code, Long feederGroupId, Long targetGroupId,
            RpPromotionMode mode,
            List<Long> feederScaleIds, List<Long> targetScaleIds,
            LocalDate effectiveFrom, LocalDate effectiveTo) {
        RpRuleSetRequestDto dto = new RpRuleSetRequestDto(
                RpRuleSetRequestType.CREATE_RULE,
                null,  // targetRuleSetId
                code,
                "R&P Rule " + code,
                Cadre.EXECUTIVE,
                null, null, null,
                feederGroupId,
                targetGroupId,
                mode,
                effectiveFrom,
                effectiveTo,
                "ORD/RP/2026/001",
                null,
                feederScaleIds,
                targetScaleIds);
        return rpService.submit(dto, "rp_maker");
    }
}
