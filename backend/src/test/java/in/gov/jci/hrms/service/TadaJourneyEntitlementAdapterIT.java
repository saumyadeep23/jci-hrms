package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcTadaEntitlement;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.TadaJourneyEntitlement;
import in.gov.jci.hrms.entity.TadaPolicy;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.TadaJourneyEntitlementRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mandatory acceptance suite — Gates A–D for the TA/DA journey entitlement adapter.
 *
 * <p>Uses Testcontainers isolated DB (jcihrms_it_*) — never touches operational jcihrms.
 * V175 seeds: JCI_TADA_2017 policy (ACTIVE, effective 2017-04-01, version 1) +
 * 59 journey rows (45 RAIL + 9 AIR + 5 WATER).
 *
 * <p>Grade hierarchy (post-V173.1 rename): BLC-C=1, BLC-D=2, E7=3, E6=4, E5=5,
 * E4=6, E3=7, E2=8, E1=9, E0=10, S5=11, S4=12, S3=13, S2=14, S1=15.
 *
 * <p>Admissibility:
 * <ul>
 *   <li>RAIL/AC_1: admissible for hierarchy ≤ 4 (BLC-C, BLC-D, E7, E6)</li>
 *   <li>RAIL/AC_2: admissible for hierarchy 5–9 (E5–E1)</li>
 *   <li>RAIL/CHAIR_CAR: admissible for hierarchy ≥ 10 (E0–S1)</li>
 *   <li>AIR/BUSINESS: hierarchy 1–2 (BLC-C, BLC-D)</li>
 *   <li>AIR/ECONOMY: hierarchy 3–9 (E7–E1)</li>
 *   <li>WATER/FIRST_CLASS: hierarchy 1–2 (BLC-C, BLC-D)</li>
 *   <li>WATER/SECOND_CLASS: hierarchy 3–5 (E7, E6, E5)</li>
 *   <li>E2 (hierarchy 8): no WATER row by design — missing = UNRESOLVED, not inferred.</li>
 * </ul>
 */
@SpringBootTest
@Transactional
class TadaJourneyEntitlementAdapterIT {

    private static final LocalDate DATE_2026 = LocalDate.of(2026, 4, 1);
    private static final LocalDate DATE_BEFORE_POLICY = LocalDate.of(2010, 1, 1);

    @Autowired private TadaJourneyEntitlementAdapter adapter;
    @Autowired private TadaPolicyRepository policyRepo;
    @Autowired private TadaJourneyEntitlementRepository entitlementRepo;
    @Autowired private GradeScaleMasterRepository gradeRepo;
    @Autowired private Environment env;

    // ── DB isolation proof ────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", ""))
                .matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ═══════════════════════════════════════════════════════════════════════
    // GATE A — Schema validation and seeding
    // ═══════════════════════════════════════════════════════════════════════

    @Test
    void tc_ja01_policySeeded_JCI_TADA_2017_activeAndCorrect() {
        List<TadaPolicy> policies = policyRepo.findActiveLtcPoliciesAsOf(DATE_2026);
        assertThat(policies).hasSize(1);
        TadaPolicy p = policies.get(0);
        assertThat(p.getPolicyCode()).isEqualTo("JCI_TADA_2017");
        assertThat(p.getStatus()).isEqualTo("ACTIVE");
        assertThat(p.getVersion()).isEqualTo(1);
        assertThat(p.getEffectiveFrom()).isEqualTo(LocalDate.of(2017, 4, 1));
        assertThat(p.getEffectiveTo()).isNull();
        assertThat(p.isApplicableForLtc()).isTrue();
    }

    @Test
    void tc_ja02_exactly59JourneyRowsSeeded() {
        TadaPolicy policy = policyRepo.findActiveLtcPoliciesAsOf(DATE_2026).get(0);
        List<TadaJourneyEntitlement> all = entitlementRepo.findAll();
        long forPolicy = all.stream()
                .filter(r -> r.getPolicy().getId().equals(policy.getId()))
                .count();
        assertThat(forPolicy).isEqualTo(59);
    }

    @Test
    void tc_ja03_journeyRowBreakdown_45Rail_9Air_5Water() {
        TadaPolicy policy = policyRepo.findActiveLtcPoliciesAsOf(DATE_2026).get(0);
        List<TadaJourneyEntitlement> all = entitlementRepo.findAll();
        long policyId = policy.getId();

        long rail  = all.stream().filter(r -> r.getPolicy().getId().equals(policyId) && "RAIL".equals(r.getJourneyMode())).count();
        long air   = all.stream().filter(r -> r.getPolicy().getId().equals(policyId) && "AIR".equals(r.getJourneyMode())).count();
        long water = all.stream().filter(r -> r.getPolicy().getId().equals(policyId) && "WATER".equals(r.getJourneyMode())).count();

        assertThat(rail).isEqualTo(45);
        assertThat(air).isEqualTo(9);
        assertThat(water).isEqualTo(5);
    }

    @Test
    void tc_ja04_hibernateSchemaValidation_passes() {
        // Implicit: @SpringBootTest validates Hibernate mapping against the DB schema.
        // If schema/entity mismatch exists, the application context fails to start.
        // This test is a named placeholder to make Gate A explicit in the report.
        assertThat(adapter).isNotNull();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // GATE B — Exact resolution: scale / policy / mode / category
    // ═══════════════════════════════════════════════════════════════════════

    @Test
    void tc_jb01_blcC_rail_ac1_resolved_classCode1A() {
        GradeScaleMaster scale = grade("BLC-C"); // hierarchy 1
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_1", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.resolvable()).isTrue();
        assertThat(ent.admissible()).isTrue();
        assertThat(ent.classCode()).isEqualTo("1A");
        assertThat(ent.classLabel()).isEqualTo("AC First Class");
        assertThat(ent.policyCode()).isEqualTo("JCI_TADA_2017");
        assertThat(ent.policyVersion()).isEqualTo(1);
        assertThat(ent.gradeScaleCode()).isEqualTo("BLC-C");
        assertThat(ent.selectedJourneyMode()).isEqualTo("RAIL");
        assertThat(ent.selectedTravelCategory()).isEqualTo("AC_1");
        assertThat(ent.businessDate()).isEqualTo(DATE_2026);
        assertThat(ent.journeyRowId()).isPositive();
        assertThat(ent.gradeScaleId()).isEqualTo(scale.getId());
        assertThat(ent.policyId()).isPositive();
    }

    @Test
    void tc_jb02_blcD_rail_ac1_resolved_classCode1A() {
        GradeScaleMaster scale = grade("BLC-D"); // hierarchy 2
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_1", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("1A");
        assertThat(ent.gradeScaleCode()).isEqualTo("BLC-D");
    }

    @Test
    void tc_jb03_blcC_air_business_resolved_classCodeBC() {
        GradeScaleMaster scale = grade("BLC-C"); // hierarchy 1
        LtcTadaEntitlement ent = adapter.resolve(scale, "AIR", "BUSINESS", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("BC");
        assertThat(ent.classLabel()).isEqualTo("Business Class");
        assertThat(ent.airEligible()).isTrue(); // journeyMode=AIR + admissible=true → airEligible=true
    }

    @Test
    void tc_jb04_e5_rail_ac2_resolved_classCode2A() {
        GradeScaleMaster scale = grade("E5"); // hierarchy 5
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_2", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("2A");
        assertThat(ent.classLabel()).isEqualTo("AC 2-Tier");
        assertThat(ent.gradeScaleCode()).isEqualTo("E5");
    }

    @Test
    void tc_jb05_s1_rail_chairCar_resolved_classCodeCC() {
        GradeScaleMaster scale = grade("S1"); // hierarchy 15
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "CHAIR_CAR", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("CC");
        assertThat(ent.classLabel()).isEqualTo("Chair Car");
    }

    @Test
    void tc_jb06_e7_rail_ac1_hierarchy3_admissibleForAc1() {
        GradeScaleMaster scale = grade("E7"); // hierarchy 3 (≤ 4 → AC_1 admissible)
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_1", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.admissible()).isTrue();
    }

    @Test
    void tc_jb07_e5_air_economy_hierarchy5_admissibleForAirEconomy() {
        GradeScaleMaster scale = grade("E5"); // hierarchy 5 (3–9 → AIR/ECONOMY)
        LtcTadaEntitlement ent = adapter.resolve(scale, "AIR", "ECONOMY", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("EC");
        assertThat(ent.airEligible()).isTrue();
    }

    @Test
    void tc_jb08_blcC_water_firstClass_hierarchy1_resolved() {
        GradeScaleMaster scale = grade("BLC-C"); // hierarchy 1
        LtcTadaEntitlement ent = adapter.resolve(scale, "WATER", "FIRST_CLASS", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("FC");
    }

    @Test
    void tc_jb09_e7_water_secondClass_hierarchy3_resolved() {
        GradeScaleMaster scale = grade("E7"); // hierarchy 3 (3–5 → WATER/SECOND_CLASS)
        LtcTadaEntitlement ent = adapter.resolve(scale, "WATER", "SECOND_CLASS", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("SC");
    }

    // ═══════════════════════════════════════════════════════════════════════
    // GATE C — Mode / category discrimination + E2 WATER missing
    // ═══════════════════════════════════════════════════════════════════════

    @Test
    void tc_jc01_e5_rail_ac1_nonAdmissible_hierarchy5ExceedsAc1Threshold() {
        GradeScaleMaster scale = grade("E5"); // hierarchy 5; AC_1 admissible only for ≤ 4
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_1", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_NON_ADMISSIBLE);
        assertThat(ent.resolvable()).isFalse();
        assertThat(ent.admissible()).isFalse();
        assertThat(ent.classCode()).isEqualTo("1A"); // row exists, just not admissible
        assertThat(ent.policyCode()).isEqualTo("JCI_TADA_2017");
    }

    @Test
    void tc_jc02_blcC_rail_ac2_nonAdmissible_hierarchy1BelowAc2Range() {
        GradeScaleMaster scale = grade("BLC-C"); // hierarchy 1; AC_2 admissible only for 5–9
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_2", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_NON_ADMISSIBLE);
        assertThat(ent.resolvable()).isFalse();
        assertThat(ent.admissible()).isFalse();
    }

    @Test
    void tc_jc03_s1_rail_ac1_nonAdmissible_staffGradeAboveAc1Range() {
        GradeScaleMaster scale = grade("S1"); // hierarchy 15; AC_1 admissible only for ≤ 4
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_1", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_NON_ADMISSIBLE);
        assertThat(ent.admissible()).isFalse();
    }

    @Test
    void tc_jc04_e2_water_secondClass_unresolved_e2HasNoWaterRowByDesign() {
        // E2 hierarchy=8 is outside the WATER seeding range (1–5).
        // Missing row → UNRESOLVED (not inferred, not NON_ADMISSIBLE).
        GradeScaleMaster scale = grade("E2");
        LtcTadaEntitlement ent = adapter.resolve(scale, "WATER", "SECOND_CLASS", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
        assertThat(ent.derivedFrom()).contains("E2");
    }

    @Test
    void tc_jc05_e2_water_firstClass_unresolved_e2HasNoWaterRowByDesign() {
        GradeScaleMaster scale = grade("E2");
        LtcTadaEntitlement ent = adapter.resolve(scale, "WATER", "FIRST_CLASS", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jc06_s1_air_economy_unresolved_noAirRowForStaff() {
        // Staff grades (hierarchy 10–15) have no AIR rows at all.
        GradeScaleMaster scale = grade("S1"); // hierarchy 15
        LtcTadaEntitlement ent = adapter.resolve(scale, "AIR", "ECONOMY", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jc07_e6_water_secondClass_hierarchy4_resolved() {
        GradeScaleMaster scale = grade("E6"); // hierarchy 4 (3–5 → WATER/SECOND_CLASS)
        LtcTadaEntitlement ent = adapter.resolve(scale, "WATER", "SECOND_CLASS", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.classCode()).isEqualTo("SC");
    }

    @Test
    void tc_jc08_e4_water_secondClass_hierarchy6_unresolved_outsideWaterRange() {
        // E4 hierarchy=6 is outside WATER seeding range (1–5).
        GradeScaleMaster scale = grade("E4"); // hierarchy 6
        LtcTadaEntitlement ent = adapter.resolve(scale, "WATER", "SECOND_CLASS", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // GATE D — Fail-closed: null inputs, date boundaries, inactive/future policy
    // ═══════════════════════════════════════════════════════════════════════

    @Test
    void tc_jd01_nullGradeScale_returnsUnresolved() {
        LtcTadaEntitlement ent = adapter.resolve(null, "RAIL", "AC_1", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jd02_nullJourneyMode_returnsUnresolved() {
        GradeScaleMaster scale = grade("E5");
        LtcTadaEntitlement ent = adapter.resolve(scale, null, "AC_2", DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jd03_nullTravelCategory_returnsUnresolved() {
        GradeScaleMaster scale = grade("E5");
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", null, DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jd04_nullBusinessDate_returnsUnresolved() {
        GradeScaleMaster scale = grade("E5");
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_2", null);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jd05_dateBeforePolicyEffective_returnsNotConfigured() {
        // JCI_TADA_2017 effective from 2017-04-01; a date in 2010 has no active policy.
        GradeScaleMaster scale = grade("E5");
        LtcTadaEntitlement ent = adapter.resolve(scale, "RAIL", "AC_2", DATE_BEFORE_POLICY);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_NOT_CONFIGURED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jd06_resolveGeneral_nullGradeScale_returnsUnresolved() {
        LtcTadaEntitlement ent = adapter.resolveGeneral(null, DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
        assertThat(ent.resolvable()).isFalse();
    }

    @Test
    void tc_jd07_resolveGeneral_withGradeScale_policyExists_returnsResolved() {
        GradeScaleMaster scale = grade("E5");
        LtcTadaEntitlement ent = adapter.resolveGeneral(scale, DATE_2026);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.resolvable()).isTrue();
        assertThat(ent.sourceRuleCode()).isEqualTo("JCI_TADA_2017");
        assertThat(ent.sourceRuleVersion()).isEqualTo(1);
        // General check: no specific mode/category yet — classCode not populated
        assertThat(ent.trainClass()).isNull();
    }

    @Test
    void tc_jd08_resolveGeneral_dateBeforePolicy_returnsNotConfigured() {
        GradeScaleMaster scale = grade("BLC-C");
        LtcTadaEntitlement ent = adapter.resolveGeneral(scale, DATE_BEFORE_POLICY);

        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_NOT_CONFIGURED);
        assertThat(ent.resolvable()).isFalse();
    }

    // ── Private helpers ─────────────────────────────────────────────────────────

    private GradeScaleMaster grade(String scaleCode) {
        return gradeRepo.findByScaleCode(scaleCode)
                .orElseThrow(() -> new IllegalStateException(
                        "Grade scale '" + scaleCode + "' not found — check V48/V173.1 migrations"));
    }
}
