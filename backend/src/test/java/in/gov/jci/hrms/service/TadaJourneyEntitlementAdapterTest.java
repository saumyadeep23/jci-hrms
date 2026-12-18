package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaJourneyResolution;
import in.gov.jci.hrms.dto.TadaPolicyResolutionState;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.TadaJourneyEntitlement;
import in.gov.jci.hrms.entity.TadaPolicy;
import in.gov.jci.hrms.repository.TadaJourneyEntitlementRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Unit tests for {@code resolveTour} - the Tour-context counterpart of {@code resolve} (LTC). */
@ExtendWith(MockitoExtension.class)
class TadaJourneyEntitlementAdapterTest {

    private static final LocalDate DATE = LocalDate.of(2026, 4, 1);

    @Mock private TadaPolicyRepository policyRepository;
    @Mock private TadaJourneyEntitlementRepository entitlementRepository;

    private TadaJourneyEntitlementAdapter adapter;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        adapter = new TadaJourneyEntitlementAdapter(policyRepository, entitlementRepository);
    }

    @SuppressWarnings("unchecked")
    private static <T> T newProtectedInstance(Class<T> type) {
        try {
            Constructor<T> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private TadaPolicy activePolicy() {
        TadaPolicy policy = newProtectedInstance(TadaPolicy.class);
        ReflectionTestUtils.setField(policy, "id", 1L);
        ReflectionTestUtils.setField(policy, "policyCode", "JCI_TADA_2017");
        ReflectionTestUtils.setField(policy, "version", 1L);
        ReflectionTestUtils.setField(policy, "effectiveFrom", LocalDate.of(2017, 1, 1));
        return policy;
    }

    private GradeScaleMaster gradeScale() {
        GradeScaleMaster gs = new GradeScaleMaster("E5", Cadre.EXECUTIVE, 5, false, new BigDecimal("50000"), new BigDecimal("90000"));
        ReflectionTestUtils.setField(gs, "id", 10L);
        return gs;
    }

    private TadaJourneyEntitlement row(boolean admissible) {
        TadaJourneyEntitlement row = newProtectedInstance(TadaJourneyEntitlement.class);
        ReflectionTestUtils.setField(row, "id", 100L);
        ReflectionTestUtils.setField(row, "admissible", admissible);
        ReflectionTestUtils.setField(row, "classCode", "EC");
        ReflectionTestUtils.setField(row, "classLabel", "Economy");
        ReflectionTestUtils.setField(row, "fareBasis", "ACTUAL");
        return row;
    }

    @Test
    void resolveTour_noActivePolicy_notConfigured() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of());

        TadaJourneyResolution res = adapter.resolveTour(gradeScale(), "AIR", "ECONOMY", DATE);

        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.NOT_CONFIGURED);
        assertThat(res.resolvable()).isFalse();
    }

    @Test
    void resolveTour_ambiguousPolicy_unresolved() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy(), activePolicy()));

        TadaJourneyResolution res = adapter.resolveTour(gradeScale(), "AIR", "ECONOMY", DATE);

        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.UNRESOLVED);
    }

    @Test
    void resolveTour_noMatchingRow_unresolved() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(entitlementRepository.findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForTour(
                1L, 10L, "AIR", "ECONOMY", true, true)).thenReturn(Optional.empty());

        TadaJourneyResolution res = adapter.resolveTour(gradeScale(), "AIR", "ECONOMY", DATE);

        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.UNRESOLVED);
    }

    @Test
    void resolveTour_rowNotAdmissible_nonAdmissible() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(entitlementRepository.findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForTour(
                1L, 10L, "AIR", "ECONOMY", true, true)).thenReturn(Optional.of(row(false)));

        TadaJourneyResolution res = adapter.resolveTour(gradeScale(), "AIR", "ECONOMY", DATE);

        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.NON_ADMISSIBLE);
        assertThat(res.resolvable()).isFalse();
    }

    @Test
    void resolveTour_admissibleRow_resolvedWithFullEvidence() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(entitlementRepository.findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForTour(
                1L, 10L, "AIR", "ECONOMY", true, true)).thenReturn(Optional.of(row(true)));

        TadaJourneyResolution res = adapter.resolveTour(gradeScale(), "AIR", "ECONOMY", DATE);

        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.RESOLVED);
        assertThat(res.resolvable()).isTrue();
        assertThat(res.classCode()).isEqualTo("EC");
        assertThat(res.fareBasis()).isEqualTo("ACTUAL");
        assertThat(res.policyCode()).isEqualTo("JCI_TADA_2017");
        assertThat(res.journeyRowId()).isEqualTo(100L);
    }

    @Test
    void resolveTour_nullGradeScale_unresolved() {
        TadaJourneyResolution res = adapter.resolveTour(null, "AIR", "ECONOMY", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.UNRESOLVED);
    }
    @Test
    void sleeperCategoryResolvesExistingConventionalEntitlement() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(entitlementRepository.findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForTour(
                1L, 10L, "RAIL", "CONVENTIONAL", true, true)).thenReturn(Optional.of(row(true)));
        assertThat(adapter.resolveTour(gradeScale(), "RAIL", "SLEEPER", DATE).resolvable()).isTrue();
    }

}
