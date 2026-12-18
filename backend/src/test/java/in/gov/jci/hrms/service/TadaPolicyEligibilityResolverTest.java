package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaDaDurationResolution;
import in.gov.jci.hrms.dto.TadaLocalTourResolution;
import in.gov.jci.hrms.dto.TadaOutstationResolution;
import in.gov.jci.hrms.dto.TadaPolicyResolutionState;
import in.gov.jci.hrms.dto.TadaRoadResolution;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.TadaDaDurationSlab;
import in.gov.jci.hrms.entity.TadaLocalTourEntitlement;
import in.gov.jci.hrms.entity.TadaOutstationEntitlement;
import in.gov.jci.hrms.entity.TadaPolicy;
import in.gov.jci.hrms.entity.TadaRoadEntitlement;
import in.gov.jci.hrms.repository.TadaDaDurationSlabRepository;
import in.gov.jci.hrms.repository.TadaLocalTourEntitlementRepository;
import in.gov.jci.hrms.repository.TadaOutstationEntitlementRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import in.gov.jci.hrms.repository.TadaRoadEntitlementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Unit tests for outputs #2-#5 of the shared TA/DA resolver (road, local-tour, outstation,
 * DA-duration) - each exercised through its full fail-closed state set. Output #1 (journey) is
 * exercised in {@link TadaJourneyEntitlementAdapterTest} since this resolver only delegates to it.
 * {@code tada_rate_master} is never referenced anywhere in this resolver, by construction (no such
 * dependency is even injected).
 */
@ExtendWith(MockitoExtension.class)
class TadaPolicyEligibilityResolverTest {

    private static final LocalDate DATE = LocalDate.of(2026, 4, 1);

    @Mock private TadaPolicyRepository policyRepository;
    @Mock private TadaRoadEntitlementRepository roadRepository;
    @Mock private TadaLocalTourEntitlementRepository localTourRepository;
    @Mock private TadaOutstationEntitlementRepository outstationRepository;
    @Mock private TadaDaDurationSlabRepository durationSlabRepository;
    @Mock private TadaJourneyEntitlementAdapter journeyEntitlementAdapter;

    private TadaPolicyEligibilityResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new TadaPolicyEligibilityResolver(policyRepository, roadRepository, localTourRepository,
                outstationRepository, durationSlabRepository, journeyEntitlementAdapter);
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

    // ================= Road (output #2) =================

    @Test
    void resolveRoad_noActivePolicy_notConfigured() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of());
        TadaRoadResolution res = resolver.resolveRoad(gradeScale(), "AUTO", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.NOT_CONFIGURED);
    }

    @Test
    void resolveRoad_noMatchingRow_unresolved() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(roadRepository.findByPolicy_IdAndGradeScale_IdAndVehicleTypeAndActiveTrue(1L, 10L, "AUTO")).thenReturn(List.of());
        TadaRoadResolution res = resolver.resolveRoad(gradeScale(), "AUTO", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.UNRESOLVED);
    }

    @Test
    void resolveRoad_nonAdmissibleRow_nonAdmissible() {
        TadaRoadEntitlement row = newProtectedInstance(TadaRoadEntitlement.class);
        ReflectionTestUtils.setField(row, "id", 50L);
        ReflectionTestUtils.setField(row, "admissible", false);
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(roadRepository.findByPolicy_IdAndGradeScale_IdAndVehicleTypeAndActiveTrue(1L, 10L, "AUTO")).thenReturn(List.of(row));

        TadaRoadResolution res = resolver.resolveRoad(gradeScale(), "AUTO", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.NON_ADMISSIBLE);
        assertThat(res.resolvable()).isFalse();
    }

    @Test
    void resolveRoad_admissibleRow_resolvedWithRateAndMax() {
        TadaRoadEntitlement row = newProtectedInstance(TadaRoadEntitlement.class);
        ReflectionTestUtils.setField(row, "id", 50L);
        ReflectionTestUtils.setField(row, "admissible", true);
        ReflectionTestUtils.setField(row, "fareBasis", "ACTUAL_UP_TO_RATE_CEILING");
        ReflectionTestUtils.setField(row, "ratePerKm", new BigDecimal("8.00"));
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(roadRepository.findByPolicy_IdAndGradeScale_IdAndVehicleTypeAndActiveTrue(1L, 10L, "AUTO")).thenReturn(List.of(row));

        TadaRoadResolution res = resolver.resolveRoad(gradeScale(), "AUTO", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.RESOLVED);
        assertThat(res.ratePerKm()).isEqualByComparingTo("8.00");
        assertThat(res.fareBasis()).isEqualTo("ACTUAL_UP_TO_RATE_CEILING");
    }

    // ================= Local tour (output #3) =================

    @Test
    void resolveLocalTour_noMatchingRow_unresolved() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(localTourRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(1L, 10L)).thenReturn(List.of());
        TadaLocalTourResolution res = resolver.resolveLocalTour(gradeScale(), DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.UNRESOLVED);
    }

    @Test
    void resolveLocalTour_row_resolved() {
        TadaLocalTourEntitlement row = newProtectedInstance(TadaLocalTourEntitlement.class);
        ReflectionTestUtils.setField(row, "id", 60L);
        ReflectionTestUtils.setField(row, "minimumDistanceKm", new BigDecimal("8.00"));
        ReflectionTestUtils.setField(row, "dailyRate", new BigDecimal("300.00"));
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(localTourRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(1L, 10L)).thenReturn(List.of(row));

        TadaLocalTourResolution res = resolver.resolveLocalTour(gradeScale(), DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.RESOLVED);
        assertThat(res.dailyRate()).isEqualByComparingTo("300.00");
        assertThat(res.minimumDistanceKm()).isEqualByComparingTo("8.00");
    }

    // ================= Outstation (output #4) =================

    @Test
    void resolveOutstation_noMatchingRow_unresolved() {
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(outstationRepository.findByPolicy_IdAndGradeScale_IdAndCityCategoryAndActiveTrue(1L, 10L, "X_CITY")).thenReturn(List.of());
        TadaOutstationResolution res = resolver.resolveOutstation(gradeScale(), "X_CITY", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.UNRESOLVED);
    }

    @Test
    void resolveOutstation_row_resolvedWithRawBasisFields() {
        TadaOutstationEntitlement row = newProtectedInstance(TadaOutstationEntitlement.class);
        ReflectionTestUtils.setField(row, "id", 70L);
        ReflectionTestUtils.setField(row, "roomRentBasis", "CEILING");
        ReflectionTestUtils.setField(row, "roomRentAmount", new BigDecimal("2000.00"));
        ReflectionTestUtils.setField(row, "daBasis", "FIXED");
        ReflectionTestUtils.setField(row, "daAmount", new BigDecimal("500.00"));
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(outstationRepository.findByPolicy_IdAndGradeScale_IdAndCityCategoryAndActiveTrue(1L, 10L, "X_CITY")).thenReturn(List.of(row));

        TadaOutstationResolution res = resolver.resolveOutstation(gradeScale(), "X_CITY", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.RESOLVED);
        assertThat(res.roomRentBasis()).isEqualTo("CEILING");
        assertThat(res.roomRentAmount()).isEqualByComparingTo("2000.00");
        assertThat(res.daBasis()).isEqualTo("FIXED");
        assertThat(res.daAmount()).isEqualByComparingTo("500.00");
    }

    // ================= DA duration (output #5) =================

    private TadaDaDurationSlab slab(String applicableTo, Integer min, boolean minIncl, Integer max, boolean maxIncl, String pct) {
        TadaDaDurationSlab s = newProtectedInstance(TadaDaDurationSlab.class);
        ReflectionTestUtils.setField(s, "id", 90L);
        ReflectionTestUtils.setField(s, "applicableTo", applicableTo);
        ReflectionTestUtils.setField(s, "minMinutes", min);
        ReflectionTestUtils.setField(s, "minInclusive", minIncl);
        ReflectionTestUtils.setField(s, "maxMinutes", max);
        ReflectionTestUtils.setField(s, "maxInclusive", maxIncl);
        ReflectionTestUtils.setField(s, "ratePercent", new BigDecimal(pct));
        return s;
    }

    @Test
    void resolveDaDuration_noMatchingSlab_policyConfigurationGap() {
        // The known exact-boundary gap: a slab (180, 360] exclusive-of-180 leaves exactly 180 uncovered.
        TadaDaDurationSlab s = slab("OUTSTATION", 180, false, 360, true, "50");
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(durationSlabRepository.findByPolicy_IdAndActiveTrue(1L)).thenReturn(List.of(s));

        TadaDaDurationResolution res = resolver.resolveDaDuration(180, "OUTSTATION", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.POLICY_CONFIGURATION_GAP);
        assertThat(res.resolvable()).isFalse();
    }

    @Test
    void resolveDaDuration_matchingSlab_resolvedWithRatePercent() {
        TadaDaDurationSlab s = slab("OUTSTATION", 180, false, 360, true, "50");
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(durationSlabRepository.findByPolicy_IdAndActiveTrue(1L)).thenReturn(List.of(s));

        TadaDaDurationResolution res = resolver.resolveDaDuration(300, "OUTSTATION", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.RESOLVED);
        assertThat(res.ratePercent()).isEqualByComparingTo("50");
    }

    @Test
    void resolveDaDuration_slabMarkedBoth_alsoMatchesLocalTourContext() {
        TadaDaDurationSlab s = slab("BOTH", 0, true, 180, true, "0");
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(durationSlabRepository.findByPolicy_IdAndActiveTrue(1L)).thenReturn(List.of(s));

        TadaDaDurationResolution res = resolver.resolveDaDuration(90, "LOCAL_TOUR", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.RESOLVED);
    }

    @Test
    void resolveDaDuration_overlappingSlabs_unresolved() {
        TadaDaDurationSlab a = slab("OUTSTATION", 0, true, 500, true, "50");
        TadaDaDurationSlab b = slab("OUTSTATION", 0, true, 500, true, "70");
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(durationSlabRepository.findByPolicy_IdAndActiveTrue(1L)).thenReturn(List.of(a, b));

        TadaDaDurationResolution res = resolver.resolveDaDuration(300, "OUTSTATION", DATE);
        assertThat(res.state()).isEqualTo(TadaPolicyResolutionState.UNRESOLVED);
    }

    // ================= tada_rate_master is never used =================

    @Test
    void resolver_hasNoTadaRateMasterDependencyInjected() {
        for (var field : TadaPolicyEligibilityResolver.class.getDeclaredFields()) {
            assertThat(field.getType().getSimpleName()).doesNotContainIgnoringCase("RateMaster");
        }
    }
    @Test
    void ownCarResolvesTheSameConfiguredTaxiRate() {
        TadaRoadEntitlement row = newProtectedInstance(TadaRoadEntitlement.class);
        ReflectionTestUtils.setField(row, "id", 50L); ReflectionTestUtils.setField(row, "admissible", true);
        ReflectionTestUtils.setField(row, "fareBasis", "ACTUAL_UP_TO_RATE_CEILING");
        ReflectionTestUtils.setField(row, "ratePerKm", new BigDecimal("16.00"));
        when(policyRepository.findActiveTourPoliciesAsOf(DATE)).thenReturn(List.of(activePolicy()));
        when(roadRepository.findByPolicy_IdAndGradeScale_IdAndVehicleTypeAndActiveTrue(1L, 10L, "TAXI")).thenReturn(List.of(row));
        assertThat(resolver.resolveRoad(gradeScale(), "CAR", DATE).ratePerKm()).isEqualByComparingTo("16");
        assertThat(resolver.resolveRoad(gradeScale(), "OWN_CAR", DATE).roadRowId()).isEqualTo(50L);
    }

}
