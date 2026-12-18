package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TadaDaDurationResolution;
import in.gov.jci.hrms.dto.TadaJourneyResolution;
import in.gov.jci.hrms.dto.TadaOutstationResolution;
import in.gov.jci.hrms.dto.TravelClaimCalculationResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.CityCategory;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.HraCategory;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimTourLocation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.TravelClaimCalculationBlockedException;
import in.gov.jci.hrms.repository.TravelClaimCalculationSnapshotRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimOvernightStayRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TravelClaimCalculationServiceTest {

    private static final Long CLAIM_ID = 1L;
    private static final String EMPLOYEE_CODE = "EMP-001";

    @Mock private TravelClaimRepository claimRepository;
    @Mock private TravelClaimJourneyLegRepository legRepository;
    @Mock private TravelClaimOvernightStayRepository stayRepository;
    @Mock private TravelClaimCalculationSnapshotRepository snapshotRepository;
    @Mock private TadaPolicyEligibilityResolver resolver;
    @Mock private TravelClassMasterService travelClasses;
    @Mock private in.gov.jci.hrms.repository.TravelClaimDocumentRepository documents;

    private TravelClaimCalculationService service;
    private GradeScaleMaster gradeScale;

    @BeforeEach
    void setUp() {
        service = new TravelClaimCalculationService(
                claimRepository, legRepository, stayRepository, snapshotRepository, resolver, new ObjectMapper(), travelClasses, documents);
        org.mockito.Mockito.lenient().when(travelClasses.compare(any(), any(), any(), any(), any()))
                .thenReturn(new TravelClassMasterService.Comparison("WITHIN_ENTITLEMENT", "Class checked"));
        gradeScale = new GradeScaleMaster("E5", Cadre.EXECUTIVE, 5, false, new BigDecimal("50000"), new BigDecimal("90000"));
        ReflectionTestUtils.setField(gradeScale, "id", 10L);
    }

    private TravelClaim claim(String employeeCode, GradeScaleMaster gs) {
        Department dept = new Department("ENG", "Engineering");
        Designation designation = new Designation("Manager");
        designation.setGradeScale(gs);
        Employee employee = new Employee(employeeCode, "Asha", "Rao", "asha.rao@example.com",
                LocalDate.of(2020, 1, 1), dept, designation);
        ReflectionTestUtils.setField(employee, "id", 99L);

        TravelClaim claim = new TravelClaim();
        claim.setEmployee(employee);
        claim.setEmployeeCode(employeeCode);
        claim.setTourStartDate(LocalDate.of(2026, 3, 1));
        claim.setTourEndDate(LocalDate.of(2026, 3, 1));
        ReflectionTestUtils.setField(claim, "id", CLAIM_ID);
        return claim;
    }

    private TravelClaimJourneyLeg airLeg(LocalDate date, BigDecimal fareAmount) {
        TravelClaimJourneyLeg leg = new TravelClaimJourneyLeg();
        leg.setSequenceNo(1);
        leg.setDepartureStation("A");
        leg.setDepartureDate(date);
        leg.setDepartureTime(LocalTime.of(9, 0));
        leg.setArrivalStation("B");
        leg.setArrivalDate(date);
        leg.setArrivalTime(LocalTime.of(12, 0));
        leg.setJourneyMode("AIR");
        leg.setTravelCategory("ECONOMY");
        leg.setFareAmount(fareAmount);
        leg.setTourNature("LOCAL_TOUR");
        return leg;
    }

    /** Builds a canonical Tour Location resolving to the given tadaCityClass ("X_CITY" or "OTHERS"). */
    private static TravelClaimTourLocation tourLocation(String tadaCityClass) {
        HraCategory hra = new HraCategory();
        ReflectionTestUtils.setField(hra, "categoryCode", "X_CITY".equals(tadaCityClass) ? "X" : "Y");
        CityCategory city = new CityCategory();
        ReflectionTestUtils.setField(city, "hraCategory", hra);
        TravelClaimTourLocation location = new TravelClaimTourLocation();
        location.setCity(city);
        return location;
    }

    // ---- Ownership -----------------------------------------------------------------

    @Test
    void calculateAndSnapshot_wrongEmployeeCode_throwsAndNeverTouchesLegsOrSnapshot() {
        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim(EMPLOYEE_CODE, gradeScale)));

        assertThatThrownBy(() -> service.calculateAndSnapshot(CLAIM_ID, "SOMEONE-ELSE", "actor"))
                .isInstanceOf(BusinessRuleViolationException.class);

        verify(legRepository, never()).findByClaim_IdOrderBySequenceNoAsc(any());
        verify(snapshotRepository, never()).save(any());
    }

    @Test
    void calculateAndSnapshot_claimNotFound_throws() {
        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // ---- Missing Pay Scale: incomplete, but still produces a snapshot ------------------

    @Test
    void calculateAndSnapshot_noGradeScale_producesIncompleteSnapshot_noComponentsComputed() {
        TravelClaim claim = claim(EMPLOYEE_CODE, null);
        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(CLAIM_ID)).thenReturn(List.of());
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TravelClaimCalculationResponse response = service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor");

        assertThat(response.hasIncompleteInput()).isTrue();
        assertThat(response.totals().grandTotal()).isNull();
        assertThat(response.warningsAndGaps()).anyMatch(w -> w.contains("No Pay Scale"));
    }

    // ---- Journey leg: ACTUAL basis, resolvable -> computable amount --------------------

    @Test
    void calculateAndSnapshot_journeyLegActualBasis_computesEligibleAmount() {
        TravelClaim claim = claim(EMPLOYEE_CODE, gradeScale);
        TravelClaimJourneyLeg leg = airLeg(LocalDate.of(2026, 3, 1), new BigDecimal("4500.00"));
        leg.setTourNature(null); // isolate journey-leg computation from the per-day local-tour/outstation branches

        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(leg));
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(resolver.resolveJourney(eq(gradeScale), eq("AIR"), eq("ECONOMY"), any()))
                .thenReturn(TadaJourneyResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 1, 1), null,
                        100L, 10L, "E5", "AIR", "ECONOMY", "EC", "Economy", "ACTUAL", null, null, LocalDate.of(2026, 3, 1)));
        when(snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(CLAIM_ID)).thenReturn(List.of());
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TravelClaimCalculationResponse response = service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor");

        assertThat(response.journeyEligibility()).hasSize(1);
        assertThat(response.journeyEligibility().get(0).eligibleAmount()).isEqualByComparingTo("4500.00");
        assertThat(response.totals().journeyTotal()).isEqualByComparingTo("4500.00");
        assertThat(response.hasPolicyConfigurationGap()).isFalse();
        assertThat(response.hasNonAdmissibleItem()).isFalse();
        leg.setFareAmount(new BigDecimal("3200.00"));
        var refreshed = service.calculateDraftAndSnapshot(CLAIM_ID, EMPLOYEE_CODE);
        assertThat(refreshed.totals().journeyTotal()).isEqualByComparingTo("3200.00");
        assertThat(response.totals().journeyTotal()).isEqualByComparingTo("4500.00");
    }

    @Test
    void higherClassIsFlaggedAndExcludedFromPayableTotal() {
        TravelClaim claim = claim(EMPLOYEE_CODE, gradeScale);
        TravelClaimJourneyLeg leg = airLeg(LocalDate.of(2026, 3, 1), new BigDecimal("4500.00"));
        leg.setTourNature(null); // isolate journey-leg computation from the per-day local-tour/outstation branches

        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(leg));
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(resolver.resolveJourney(eq(gradeScale), eq("AIR"), eq("ECONOMY"), any()))
                .thenReturn(TadaJourneyResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 1, 1), null,
                        100L, 10L, "E5", "AIR", "ECONOMY", "EC", "Economy", "ACTUAL", null, null, LocalDate.of(2026, 3, 1)));
        when(snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(CLAIM_ID)).thenReturn(List.of());
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        when(travelClasses.compare(any(), any(), any(), any(), any())).thenReturn(
                new TravelClassMasterService.Comparison("ABOVE_ENTITLED_CLASS", "Travelled Business (rank 3); entitlement Economy (rank 1)"));
        TravelClaimCalculationResponse response = service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor");

        assertThat(response.journeyEligibility()).hasSize(1);
        assertThat(response.journeyEligibility().get(0).eligibleAmount()).isNull();
        assertThat(response.totals().journeyTotal()).isNull();
        assertThat(response.hasIncompleteInput()).isTrue();
        assertThat(response.journeyEligibility().get(0).state()).isEqualTo("ABOVE_ENTITLED_CLASS");
        assertThat(response.journeyEligibility().get(0).eligibleAmount()).isNull();
        assertThat(response.warningsAndGaps()).anyMatch(w -> w.contains("rank 3"));
        assertThat(response.hasPolicyConfigurationGap()).isFalse();
        assertThat(response.hasNonAdmissibleItem()).isFalse();
    }

    // ---- Snapshot versioning: never overwrites, always increments -----------------------

    @Test
    void calculateAndSnapshot_secondCall_usesNextVersion_notOverwritingFirst() {
        TravelClaim claim = claim(EMPLOYEE_CODE, null);
        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());

        TravelClaimCalculationSnapshot existing = new TravelClaimCalculationSnapshot();
        existing.setSnapshotVersion(1);
        when(snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(CLAIM_ID)).thenReturn(List.of(existing));

        ArgumentCaptor<TravelClaimCalculationSnapshot> captor = ArgumentCaptor.forClass(TravelClaimCalculationSnapshot.class);
        when(snapshotRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor");

        assertThat(captor.getValue().getSnapshotVersion()).isEqualTo(2);
    }

    // ---- Missing boundary time: whole-claim block, no snapshot saved --------------------

    @Test
    void calculateAndSnapshot_legMissingDepartureTime_blocksWholeCalculation_noSnapshotSaved() {
        TravelClaim claim = claim(EMPLOYEE_CODE, gradeScale);
        TravelClaimJourneyLeg leg = airLeg(LocalDate.of(2026, 3, 1), new BigDecimal("1000.00"));
        leg.setDepartureTime(null);

        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(leg));
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(resolver.resolveJourney(any(), any(), any(), any()))
                .thenReturn(TadaJourneyResolution.unresolved("n/a", LocalDate.of(2026, 3, 1)));

        assertThatThrownBy(() -> service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor"))
                .isInstanceOf(TravelClaimCalculationBlockedException.class);

        verify(snapshotRepository, never()).save(any());
    }

    // ---- Partial retention: one component deferred never blanks a sibling component -----

    @Test
    void calculateAndSnapshot_noRecordedStay_doesNotInventAccommodation() {
        TravelClaim claim = claim(EMPLOYEE_CODE, gradeScale);
        claim.setTourNature("OUTSTATION");
        TravelClaimJourneyLeg outboundAir = airLeg(LocalDate.of(2026, 3, 1), new BigDecimal("2000.00"));
        outboundAir.setTourNature("OUTSTATION");
        outboundAir.setTourLocation(tourLocation("X_CITY"));
        claim.setTourEndDate(LocalDate.of(2026, 3, 1));

        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(outboundAir));
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(resolver.resolveJourney(eq(gradeScale), eq("AIR"), eq("ECONOMY"), any()))
                .thenReturn(TadaJourneyResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 1, 1), null,
                        100L, 10L, "E5", "AIR", "ECONOMY", "EC", "Economy", "ACTUAL", null, null, LocalDate.of(2026, 3, 1)));
        when(resolver.resolveOutstation(eq(gradeScale), eq("X_CITY"), any()))
                .thenReturn(TadaOutstationResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 1, 1), null,
                        70L, 10L, "E5", "X_CITY", "ACTUAL", null, "FIXED", new BigDecimal("500.00"), null, LocalDate.of(2026, 3, 1)));
        when(resolver.resolveDaDuration(org.mockito.ArgumentMatchers.anyInt(), eq("OUTSTATION"), any()))
                .thenReturn(TadaDaDurationResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 1, 1), null,
                        90L, "OUTSTATION", 0, true, 1440, true, new BigDecimal("100"), "full day", 180, LocalDate.of(2026, 3, 1)));
        when(snapshotRepository.findByClaim_IdOrderBySnapshotVersionDesc(CLAIM_ID)).thenReturn(List.of());
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TravelClaimCalculationResponse response = service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor");

        assertThat(response.totals().journeyTotal()).isEqualByComparingTo("2000.00");
        assertThat(response.totals().accommodationTotal()).isEqualByComparingTo("0");
        assertThat(response.hasAmountDeferredToTa3()).isFalse();
        assertThat(response.totals().daTotal()).isEqualByComparingTo("500.00"); // 500 * 100% (full day, 180 min... see note below
        assertThat(response.totals().grandTotal()).isEqualByComparingTo("2500.00"); // journey + DA only; accommodation excluded, not zeroed
    }
    @Test
    void oneRecordedNightProducesOneAccommodationPaymentAndTwoDaysDa() {
        TravelClaim c = claim(EMPLOYEE_CODE, gradeScale); c.setTourNature("OUTSTATION");
        var leg = airLeg(LocalDate.of(2026, 11, 26), BigDecimal.ZERO);
        leg.setOfficeArranged(true); leg.setArrivalDate(LocalDate.of(2026, 11, 27)); leg.setArrivalTime(LocalTime.of(23, 50));
        leg.setTourLocation(tourLocation("OTHERS"));
        var stay = new in.gov.jci.hrms.entity.TravelClaimOvernightStay();
        ReflectionTestUtils.setField(stay, "id", 55L);
        stay.setSequenceNo(1); stay.setStayDate(LocalDate.of(2026, 11, 26)); stay.setNumberOfNights(1);
        stay.setCheckInDateTime(java.time.LocalDateTime.of(2026, 11, 26, 23, 30));
        stay.setCheckOutDateTime(java.time.LocalDateTime.of(2026, 11, 27, 10, 0));
        stay.setAccommodationType("HOTEL"); stay.setTourLocation(leg.getTourLocation()); stay.setClaimedAmount(new BigDecimal("1500"));
        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(c));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(leg));
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(stay));
        when(documents.existsByClaim_IdAndCategoryAndStay_Id(CLAIM_ID, "ACCOMMODATION_BILL", 55L)).thenReturn(true);
        when(resolver.resolveOutstation(eq(gradeScale), eq("OTHERS"), any())).thenReturn(
                TadaOutstationResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 1, 1), null,
                        70L, 10L, "E5", "OTHERS", "CEILING", new BigDecimal("2000"), "FIXED", new BigDecimal("560"), null, LocalDate.of(2026, 11, 26)));
        when(resolver.resolveDaDuration(org.mockito.ArgumentMatchers.anyInt(), eq("OUTSTATION"), any())).thenReturn(
                TadaDaDurationResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 1, 1), null,
                        90L, "OUTSTATION", 0, true, 1440, true, new BigDecimal("100"), "full day", 180, LocalDate.of(2026, 11, 26)));
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var response = service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor");
        assertThat(response.accommodation()).hasSize(1);
        assertThat(response.accommodation().getFirst().date()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(response.totals().accommodationTotal()).isEqualByComparingTo("1500");
        assertThat(response.totals().daTotal()).isEqualByComparingTo("1120");
        assertThat(response.totals().grandTotal()).isEqualByComparingTo("2620");
    }

    @Test
    void ownCarUsesConfiguredTaxiMileageInsteadOfRequiringASeparatePerKmEntitlement() {
        TravelClaim c = claim(EMPLOYEE_CODE, gradeScale);
        var leg = airLeg(LocalDate.of(2026, 11, 27), null);
        leg.setJourneyMode("ROAD"); leg.setRoadVehicleType("CAR"); leg.setSelfVehicleMileageClaim(true); leg.setDistanceKm(new BigDecimal("15"));
        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(c));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(leg));
        when(stayRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of());
        when(resolver.resolveRoad(eq(gradeScale), eq("CAR"), any())).thenReturn(
                in.gov.jci.hrms.dto.TadaRoadResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 4, 1), null,
                        1L, 10L, "E5", "TAXI", "ACTUAL_UP_TO_RATE_CEILING", new BigDecimal("16"), null, null, LocalDate.of(2026, 11, 27)));
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var result = service.calculateAndSnapshot(CLAIM_ID, EMPLOYEE_CODE, "actor");
        assertThat(result.roadEligibility().getFirst().state()).isEqualTo("RESOLVED");
        assertThat(result.totals().roadTotal()).isEqualByComparingTo("240");
        verify(documents, never()).existsByClaim_IdAndCategoryAndLeg_Id(any(), any(), any());
    }

    @Test void automaticDraftCalculationReplacesOldResultsEvenWithMissingBoundaryTime() {
        TravelClaim claim = claim(EMPLOYEE_CODE, gradeScale);
        var leg = airLeg(LocalDate.of(2026, 3, 1), BigDecimal.TEN);
        leg.setDepartureTime(null);
        when(claimRepository.findByIdForUpdate(CLAIM_ID)).thenReturn(Optional.of(claim));
        when(legRepository.findByClaim_IdOrderBySequenceNoAsc(CLAIM_ID)).thenReturn(List.of(leg));
        when(resolver.resolveJourney(any(), any(), any(), any()))
                .thenReturn(TadaJourneyResolution.unresolved("Draft entitlement incomplete", LocalDate.of(2026, 3, 1)));
        when(snapshotRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var result = service.calculateDraftAndSnapshot(CLAIM_ID, EMPLOYEE_CODE);
        assertThat(result.hasIncompleteInput()).isTrue();
        verify(snapshotRepository).save(any());
    }

}
