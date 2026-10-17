package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import in.gov.jci.hrms.entity.SocialCategory;
import in.gov.jci.hrms.exception.FieldErrorDetail;
import in.gov.jci.hrms.exception.FieldValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** The shared Disability-section rules used by both Onboarding and Edit Employee. */
class DisabilityProfileRulesTest {

    private static final String UDID = "AB1234567890123456";

    private final DisabilityTypeMaster vh = type(1L, "VH", true, null);
    private final DisabilityTypeMaster hh = type(2L, "HH", true, null);
    private final DisabilityTypeMaster retiredHearing = type(9L, "HEARING_IMPAIRMENT", false, "HH");
    private final DisabilityTypeMaster retiredLocomotor = type(8L, "LOCOMOTOR_MOBILITY", false, null);
    private final Map<Long, DisabilityTypeMaster> types = Map.of(1L, vh, 2L, hh, 9L, retiredHearing, 8L, retiredLocomotor);
    private final Function<Long, DisabilityTypeMaster> lookup = types::get;
    private final Predicate<String> nobodyElseHolds = udid -> false;

    private static DisabilityTypeMaster type(long id, String code, boolean active, String supersededBy) {
        DisabilityTypeMaster t = new DisabilityTypeMaster(code, code, active);
        ReflectionTestUtils.setField(t, "id", id);
        ReflectionTestUtils.setField(t, "supersededByCode", supersededBy);
        return t;
    }

    private EmployeeSocialProfile newProfile() {
        return new EmployeeSocialProfile(mock(Employee.class), SocialCategory.GEN);
    }

    private static Set<String> fields(FieldValidationException e) {
        return e.getFieldErrors().stream().map(FieldErrorDetail::field).collect(java.util.stream.Collectors.toSet());
    }

    // ---------------------------------------------------------------- not declared

    @Test
    void notDeclared_clearsTypeLegacyTextPercentageBandAndUdid() {
        EmployeeSocialProfile p = newProfile();
        p.setPwbd(true);
        p.setDisabilityTypeMaster(vh);
        p.setDisabilityType("legacy text");
        p.setDisabilityPercentage(new BigDecimal("55"));
        p.setDisabilityBand(DisabilityBand.AT_LEAST_40);
        p.setUdid(UDID);

        DisabilityProfileRules.applyFromForm(p, false, null, null, null, null, lookup, nobodyElseHolds);

        assertThat(p.isPwbd()).isFalse();
        assertThat(p.getDisabilityTypeMaster()).isNull();
        assertThat(p.getDisabilityType()).isNull();
        assertThat(p.getDisabilityPercentage()).isNull();
        assertThat(p.getDisabilityBand()).isNull();
        assertThat(p.getUdid()).isNull();
        assertThat(p.isDoubleTaEligible()).isFalse();
    }

    @Test
    void notDeclared_requiresNoDisabilityFieldsAtAll() {
        assertThatCode(() -> DisabilityProfileRules.applyFromForm(newProfile(), false, null, null, null, null, lookup, nobodyElseHolds))
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- declared: required fields

    @Test
    void declared_requiresTypeBandAndUdid_withFieldLevelErrors() {
        assertThatThrownBy(() -> DisabilityProfileRules.applyFromForm(newProfile(), true, null, null, null, null, lookup, nobodyElseHolds))
                .isInstanceOfSatisfying(FieldValidationException.class,
                        e -> assertThat(fields(e)).containsExactlyInAnyOrder("disabilityTypeId", "disabilityBand", "udid"));
    }

    @Test
    void declared_withEverythingValid_storesTypeBandAndNormalisedUdid_andLeavesThePercentageAlone() {
        EmployeeSocialProfile p = newProfile();

        DisabilityProfileRules.applyFromForm(p, true, null, 1L, DisabilityBand.AT_LEAST_40, "  ab1234567890123456 ", lookup, nobodyElseHolds);

        assertThat(p.isPwbd()).isTrue();
        assertThat(p.getDisabilityTypeMaster()).isSameAs(vh);
        assertThat(p.getDisabilityBand()).isEqualTo(DisabilityBand.AT_LEAST_40);
        assertThat(p.getUdid()).isEqualTo(UDID);
        assertThat(p.getDisabilityPercentage()).isNull();
        assertThat(p.isDoubleTaEligible()).isTrue();
    }

    @Test
    void declared_belowFortyIsNotDoubleTaEligible() {
        EmployeeSocialProfile p = newProfile();

        DisabilityProfileRules.applyFromForm(p, true, null, 1L, DisabilityBand.BELOW_40, UDID, lookup, nobodyElseHolds);

        assertThat(p.getDisabilityBand()).isEqualTo(DisabilityBand.BELOW_40);
        assertThat(p.isDoubleTaEligible()).isFalse();
    }

    // ---------------------------------------------------------------- UDID rules

    @Test
    void invalidUdid_isRejectedWithTheFormatMessage() {
        assertThatThrownBy(() -> DisabilityProfileRules.applyFromForm(newProfile(), true, null, 1L, DisabilityBand.BELOW_40, "AB123", lookup, nobodyElseHolds))
                .isInstanceOfSatisfying(FieldValidationException.class, e -> {
                    assertThat(fields(e)).containsExactly("udid");
                    assertThat(e.getFieldErrors().get(0).message()).isEqualTo(UdidSupport.MESSAGE);
                });
    }

    @Test
    void udidAlreadyRecordedForAnotherEmployee_isRejected_withoutEchoingTheValue() {
        assertThatThrownBy(() -> DisabilityProfileRules.applyFromForm(newProfile(), true, null, 1L, DisabilityBand.BELOW_40, UDID, lookup, udid -> true))
                .isInstanceOfSatisfying(FieldValidationException.class, e -> {
                    assertThat(fields(e)).containsExactly("udid");
                    assertThat(e.getMessage()).doesNotContain(UDID);
                });
    }

    // ---------------------------------------------------------------- types

    @Test
    void newSelectionOfARetiredType_isRejected() {
        assertThatThrownBy(() -> DisabilityProfileRules.applyFromForm(newProfile(), true, null, 9L, DisabilityBand.BELOW_40, UDID, lookup, nobodyElseHolds))
                .isInstanceOfSatisfying(FieldValidationException.class, e -> assertThat(fields(e)).containsExactly("disabilityTypeId"));
    }

    // ---------------------------------------------------------------- legacy leniency

    private EmployeeSocialProfile legacyHearingProfile() {
        EmployeeSocialProfile p = newProfile();
        p.setPwbd(true);
        p.setDisabilityTypeMaster(retiredHearing);   // retired category, HR has not confirmed HH yet
        p.setDisabilityPercentage(new BigDecimal("55")); // historical certified value
        return p; // no stored band (derived AT_LEAST_40), no UDID
    }

    @Test
    void legacyRecord_keepingItsRetiredTypeAndDerivedBand_needsNoUdidToSaveAnUnrelatedEdit() {
        EmployeeSocialProfile p = legacyHearingProfile();

        assertThatCode(() -> DisabilityProfileRules.applyFromForm(p, true, null, 9L, DisabilityBand.AT_LEAST_40, null, lookup, nobodyElseHolds))
                .doesNotThrowAnyException();

        assertThat(p.getDisabilityTypeMaster()).isSameAs(retiredHearing);       // never auto-replaced
        assertThat(p.getDisabilityPercentage()).isEqualByComparingTo("55");     // never overwritten
        assertThat(p.getUdid()).isNull();
    }

    @Test
    void legacyRecord_changingToTheSuggestedType_nowRequiresAUdid_thenSaves() {
        EmployeeSocialProfile p = legacyHearingProfile();

        assertThatThrownBy(() -> DisabilityProfileRules.applyFromForm(p, true, null, 2L, DisabilityBand.AT_LEAST_40, null, lookup, nobodyElseHolds))
                .isInstanceOfSatisfying(FieldValidationException.class, e -> assertThat(fields(e)).containsExactly("udid"));

        DisabilityProfileRules.applyFromForm(p, true, null, 2L, DisabilityBand.AT_LEAST_40, UDID, lookup, nobodyElseHolds);
        assertThat(p.getDisabilityTypeMaster()).isSameAs(hh);
        assertThat(p.getUdid()).isEqualTo(UDID);
    }

    @Test
    void legacyRecord_changingTheBand_requiresAUdid() {
        EmployeeSocialProfile p = legacyHearingProfile();

        assertThatThrownBy(() -> DisabilityProfileRules.applyFromForm(p, true, null, 9L, DisabilityBand.BELOW_40, null, lookup, nobodyElseHolds))
                .isInstanceOfSatisfying(FieldValidationException.class, e -> assertThat(fields(e)).containsExactly("udid"));
    }

    @Test
    void newDeclarationOnAnEmployeeWhoNeverDeclaredBefore_alwaysRequiresAUdid() {
        assertThatThrownBy(() -> DisabilityProfileRules.applyFromForm(newProfile(), true, null, 1L, DisabilityBand.BELOW_40, null, lookup, nobodyElseHolds))
                .isInstanceOfSatisfying(FieldValidationException.class, e -> assertThat(fields(e)).containsExactly("udid"));
    }

    // ---------------------------------------------------------------- band vs historical percentage

    @Test
    void chosenBandContradictingTheHistoricalPercentage_isFlaggedForHr_notCorrected() {
        EmployeeSocialProfile p = legacyHearingProfile();

        DisabilityProfileRules.applyFromForm(p, true, null, 2L, DisabilityBand.BELOW_40, UDID, lookup, nobodyElseHolds);

        assertThat(p.getDisabilityBand()).isEqualTo(DisabilityBand.BELOW_40);
        assertThat(p.getDisabilityPercentage()).isEqualByComparingTo("55");
        assertThat(p.hasLegacyPercentageConflict()).isTrue();
        assertThat(p.isDoubleTaEligible()).isFalse();   // the explicit band wins for eligibility
    }

    // ---------------------------------------------------------------- effective band for legacy records that only carry a percentage

    @Test
    void effectiveBand_isDerivedFromTheLegacyPercentage_atTheBoundaries() {
        for (String[] c : new String[][] {{"0", "BELOW_40"}, {"1", "BELOW_40"}, {"39", "BELOW_40"}, {"40", "AT_LEAST_40"}, {"100", "AT_LEAST_40"}}) {
            EmployeeSocialProfile p = newProfile();
            p.setPwbd(true);
            p.setDisabilityPercentage(new BigDecimal(c[0]));

            assertThat(p.getDisabilityBand()).as(c[0] + "% stored band").isNull();
            assertThat(p.effectiveDisabilityBand()).as(c[0] + "%").isEqualTo(DisabilityBand.valueOf(c[1]));
            assertThat(p.isDoubleTaEligible()).as(c[0] + "% eligibility").isEqualTo(c[1].equals("AT_LEAST_40"));
        }
    }

    @Test
    void anEmployeeWhoDoesNotDeclareDisability_isNeverEligible_evenWithAStalePercentage() {
        EmployeeSocialProfile p = newProfile();
        p.setPwbd(false);
        p.setDisabilityPercentage(new BigDecimal("80"));

        assertThat(p.effectiveDisabilityBand()).isNull();
        assertThat(p.isDoubleTaEligible()).isFalse();
    }

    @Test
    void declaredWithNoBandAndNoPercentage_failsClosed() {
        EmployeeSocialProfile p = newProfile();
        p.setPwbd(true);

        assertThat(p.isDoubleTaEligible()).isFalse();
    }

    // ---------------------------------------------------------------- audit protection

    @Test
    void auditSnapshot_neverContainsTheUdid_onlyAFingerprint_andShowsBandAndEligibility() {
        EmployeeSocialProfile p = newProfile();
        DisabilityProfileRules.applyFromForm(p, true, null, 1L, DisabilityBand.AT_LEAST_40, UDID, lookup, nobodyElseHolds);

        Map<String, Object> snapshot = p.auditSnapshot();

        assertThat(snapshot.toString()).doesNotContain(UDID).doesNotContain("1234567890123456");
        assertThat(snapshot).doesNotContainKey("udid");
        assertThat(snapshot.get("udidFingerprint")).isEqualTo(UdidSupport.fingerprint(UDID));
        assertThat(snapshot.get("disabilityBand")).isEqualTo(DisabilityBand.AT_LEAST_40);
        assertThat(snapshot.get("doubleTaEligible")).isEqualTo(true);

        // a UDID change alone is still visible to the audit diff, without exposing either value
        String before = String.valueOf(p.auditSnapshot().get("udidFingerprint"));
        p.setUdid("CD6543210987654321");
        assertThat(String.valueOf(p.auditSnapshot().get("udidFingerprint"))).isNotEqualTo(before);
    }
}
