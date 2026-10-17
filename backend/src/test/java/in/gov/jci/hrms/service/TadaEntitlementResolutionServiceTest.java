package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeTadaEntitlementResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.CityClass;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.TadaDaDurationSlab;
import in.gov.jci.hrms.entity.TadaJourneyEntitlement;
import in.gov.jci.hrms.entity.TadaLocalTourEntitlement;
import in.gov.jci.hrms.entity.TadaOutstationEntitlement;
import in.gov.jci.hrms.entity.TadaPolicy;
import in.gov.jci.hrms.entity.TadaRoadEntitlement;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TadaDaDurationSlabRepository;
import in.gov.jci.hrms.repository.TadaJourneyEntitlementRepository;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * TA/DA entitlement resolution - exclusively from the five authoritative policy tables
 * (tada_journey_entitlement, tada_road_entitlement, tada_local_tour_entitlement,
 * tada_outstation_entitlement, tada_da_duration_slab). tada_rate_master is never consulted.
 */
@ExtendWith(MockitoExtension.class)
class TadaEntitlementResolutionServiceTest {

    private static final Long EMPLOYEE_ID = 1L;
    private static final Long DESIGNATION_ID = 2L;
    private static final Long GRADE_SCALE_ID = 3L;
    private static final Long POLICY_ID = 4L;

    @Mock private EmployeeRepository employeeRepository;
    @Mock private TadaPolicyRepository policyRepository;
    @Mock private TadaJourneyEntitlementRepository journeyEntitlementRepository;
    @Mock private TadaDaDurationSlabRepository durationSlabRepository;
    @Mock private TadaLocalTourEntitlementRepository localTourRepository;
    @Mock private TadaOutstationEntitlementRepository outstationRepository;
    @Mock private TadaRoadEntitlementRepository roadRepository;

    private TadaEntitlementResolutionService service;
    private Department department;

    @BeforeEach
    void setUp() {
        service = new TadaEntitlementResolutionService(employeeRepository, policyRepository,
                journeyEntitlementRepository, durationSlabRepository, localTourRepository,
                outstationRepository, roadRepository);
        department = new Department("ENG", "Engineering");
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
        ReflectionTestUtils.setField(policy, "id", POLICY_ID);
        ReflectionTestUtils.setField(policy, "policyCode", "JCI_TADA_2017");
        ReflectionTestUtils.setField(policy, "policyName", "JCI TA/DA Policy 2017");
        ReflectionTestUtils.setField(policy, "status", "ACTIVE");
        ReflectionTestUtils.setField(policy, "applicableTo", "BOTH");
        ReflectionTestUtils.setField(policy, "effectiveFrom", LocalDate.of(2017, 1, 1));
        return policy;
    }

    private GradeScaleMaster gradeScale(String code) {
        GradeScaleMaster gs = new GradeScaleMaster(code, Cadre.EXECUTIVE, 5, false, new BigDecimal("50000"), new BigDecimal("90000"));
        ReflectionTestUtils.setField(gs, "id", GRADE_SCALE_ID);
        return gs;
    }

    private Employee employeeWith(Designation designation, RegionalOffice office) {
        Employee employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com",
                LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", EMPLOYEE_ID);
        if (office != null) employee.setRegionalOffice(office);
        return employee;
    }

    @Test
    void resolveForEmployee_whenEmployeeMissing_throws() {
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolveForEmployee(EMPLOYEE_ID))
                .isInstanceOf(EmployeeNotFoundException.class);
    }

    // ---- Designation is display-only, never the policy key -------------------------------

    @Test
    void resolveForEmployee_designationShownForDisplay_butNotUsedAsPolicyKey() {
        Designation designation = new Designation("Manager");
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);
        Employee employee = employeeWith(designation, null);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        when(policyRepository.findActiveTourPoliciesAsOf(any())).thenReturn(List.of());

        EmployeeTadaEntitlementResponse response = service.resolveForEmployee(EMPLOYEE_ID);

        assertThat(response.designationId()).isEqualTo(DESIGNATION_ID);
        assertThat(response.designationTitle()).isEqualTo("Manager");
        assertThat(response.gradeScaleId()).isNull();
        assertThat(response.notes()).anyMatch(n -> n.contains("No Pay Scale is recorded"));
    }

    @Test
    void resolveForEmployee_noActivePolicy_notesItAndReturnsEmptySections() {
        Designation designation = new Designation("Manager");
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);
        Employee employee = employeeWith(designation, null);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        when(policyRepository.findActiveTourPoliciesAsOf(any())).thenReturn(List.of());

        EmployeeTadaEntitlementResponse response = service.resolveForEmployee(EMPLOYEE_ID);

        assertThat(response.policy()).isNull();
        assertThat(response.journeyEntitlements()).isEmpty();
        assertThat(response.durationRules()).isEmpty();
        assertThat(response.notes()).anyMatch(n -> n.contains("No active TA/DA policy"));
    }

    // ---- DA duration rules are policy-wide - resolvable without a Pay Scale -------------------

    @Test
    void resolveForEmployee_durationRules_resolvedEvenWithoutPayScale() {
        Designation designation = new Designation("Manager"); // no grade scale set
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);
        Employee employee = employeeWith(designation, null);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));

        TadaPolicy policy = activePolicy();
        when(policyRepository.findActiveTourPoliciesAsOf(any())).thenReturn(List.of(policy));

        TadaDaDurationSlab slab = newProtectedInstance(TadaDaDurationSlab.class);
        ReflectionTestUtils.setField(slab, "id", 500L);
        ReflectionTestUtils.setField(slab, "applicableTo", "OUTSTATION");
        ReflectionTestUtils.setField(slab, "ratePercent", new BigDecimal("70"));
        ReflectionTestUtils.setField(slab, "sourceCondition", "Absence exceeds 6 hours");
        ReflectionTestUtils.setField(slab, "active", true);
        when(durationSlabRepository.findByPolicy_IdAndActiveTrue(POLICY_ID)).thenReturn(List.of(slab));

        EmployeeTadaEntitlementResponse response = service.resolveForEmployee(EMPLOYEE_ID);

        assertThat(response.durationRules()).hasSize(1);
        assertThat(response.durationRules().get(0).ratePercent()).isEqualByComparingTo("70");
        assertThat(response.journeyEntitlements()).isEmpty();
        assertThat(response.notes()).noneMatch(n -> n.contains("DA duration"));
    }

    // ---- Journey/Road/Local Tour require a Pay Scale -------------------------------------------

    @Test
    void resolveForEmployee_happyPath_resolvesAllFiveCategories() {
        GradeScaleMaster gradeScale = gradeScale("E1");
        Designation designation = new Designation("Manager");
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);
        designation.setGradeScale(gradeScale);

        RegionalOffice ro = new RegionalOffice("DEL", "Delhi RO", "Delhi", CityClass.X, true);
        Employee employee = employeeWith(designation, ro);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));

        TadaPolicy policy = activePolicy();
        when(policyRepository.findActiveTourPoliciesAsOf(any())).thenReturn(List.of(policy));
        TadaDaDurationSlab slab = newProtectedInstance(TadaDaDurationSlab.class);
        ReflectionTestUtils.setField(slab, "id", 500L);
        ReflectionTestUtils.setField(slab, "applicableTo", "BOTH");
        ReflectionTestUtils.setField(slab, "ratePercent", new BigDecimal("100"));
        ReflectionTestUtils.setField(slab, "sourceCondition", "Absence exceeds 8 hours");
        ReflectionTestUtils.setField(slab, "active", true);
        when(durationSlabRepository.findByPolicy_IdAndActiveTrue(POLICY_ID)).thenReturn(List.of(slab));

        TadaJourneyEntitlement entitlement = newProtectedInstance(TadaJourneyEntitlement.class);
        ReflectionTestUtils.setField(entitlement, "id", 99L);
        ReflectionTestUtils.setField(entitlement, "policy", policy);
        ReflectionTestUtils.setField(entitlement, "gradeScale", gradeScale);
        ReflectionTestUtils.setField(entitlement, "journeyMode", "AIR");
        ReflectionTestUtils.setField(entitlement, "travelCategory", "STANDARD");
        ReflectionTestUtils.setField(entitlement, "admissible", true);
        ReflectionTestUtils.setField(entitlement, "active", true);
        ReflectionTestUtils.setField(entitlement, "applicableForTour", true);
        when(journeyEntitlementRepository.findByPolicy_IdAndGradeScale_IdAndActiveAndApplicableForTour(POLICY_ID, GRADE_SCALE_ID, true, true))
                .thenReturn(List.of(entitlement));

        TadaRoadEntitlement road = newProtectedInstance(TadaRoadEntitlement.class);
        ReflectionTestUtils.setField(road, "id", 60L);
        ReflectionTestUtils.setField(road, "gradeScale", gradeScale);
        ReflectionTestUtils.setField(road, "vehicleType", "TAXI");
        ReflectionTestUtils.setField(road, "admissible", true);
        ReflectionTestUtils.setField(road, "active", true);
        when(roadRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(POLICY_ID, GRADE_SCALE_ID)).thenReturn(List.of(road));

        TadaLocalTourEntitlement local = newProtectedInstance(TadaLocalTourEntitlement.class);
        ReflectionTestUtils.setField(local, "id", 61L);
        ReflectionTestUtils.setField(local, "gradeScale", gradeScale);
        ReflectionTestUtils.setField(local, "minimumDistanceKm", new BigDecimal("8"));
        ReflectionTestUtils.setField(local, "active", true);
        when(localTourRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(POLICY_ID, GRADE_SCALE_ID)).thenReturn(List.of(local));

        TadaOutstationEntitlement outstation = newProtectedInstance(TadaOutstationEntitlement.class);
        ReflectionTestUtils.setField(outstation, "id", 62L);
        ReflectionTestUtils.setField(outstation, "gradeScale", gradeScale);
        ReflectionTestUtils.setField(outstation, "cityCategory", "X_CITY");
        ReflectionTestUtils.setField(outstation, "active", true);
        when(outstationRepository.findByPolicy_IdAndGradeScale_IdAndCityCategoryAndActiveTrue(eq(POLICY_ID), eq(GRADE_SCALE_ID), eq("X_CITY")))
                .thenReturn(List.of(outstation));

        EmployeeTadaEntitlementResponse response = service.resolveForEmployee(EMPLOYEE_ID);

        assertThat(response.policy().policyCode()).isEqualTo("JCI_TADA_2017");
        assertThat(response.journeyEntitlements()).hasSize(1);
        assertThat(response.roadEntitlements()).hasSize(1);
        assertThat(response.localTourEntitlements()).hasSize(1);
        assertThat(response.outstationEntitlements()).hasSize(1);
        assertThat(response.durationRules()).hasSize(1);
        assertThat(response.notes()).isEmpty();
    }

    @Test
    void resolveForEmployee_noOutstationRowForCategory_notesPerCategory_notGeneric() {
        GradeScaleMaster gradeScale = gradeScale("E1");
        Designation designation = new Designation("Manager");
        ReflectionTestUtils.setField(designation, "id", DESIGNATION_ID);
        designation.setGradeScale(gradeScale);
        RegionalOffice ro = new RegionalOffice("DEL", "Delhi RO", "Delhi", CityClass.X, true);
        Employee employee = employeeWith(designation, ro);
        when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));

        TadaPolicy policy = activePolicy();
        when(policyRepository.findActiveTourPoliciesAsOf(any())).thenReturn(List.of(policy));
        when(durationSlabRepository.findByPolicy_IdAndActiveTrue(POLICY_ID)).thenReturn(List.of());
        when(journeyEntitlementRepository.findByPolicy_IdAndGradeScale_IdAndActiveAndApplicableForTour(POLICY_ID, GRADE_SCALE_ID, true, true))
                .thenReturn(List.of());
        when(roadRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(POLICY_ID, GRADE_SCALE_ID)).thenReturn(List.of());
        when(localTourRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(POLICY_ID, GRADE_SCALE_ID)).thenReturn(List.of());
        when(outstationRepository.findByPolicy_IdAndGradeScale_IdAndCityCategoryAndActiveTrue(eq(POLICY_ID), eq(GRADE_SCALE_ID), eq("X_CITY")))
                .thenReturn(List.of());

        EmployeeTadaEntitlementResponse response = service.resolveForEmployee(EMPLOYEE_ID);

        assertThat(response.notes()).anyMatch(n -> n.contains("No journey entitlement rows"));
        assertThat(response.notes()).anyMatch(n -> n.contains("No road journey entitlement rows"));
        assertThat(response.notes()).anyMatch(n -> n.contains("No local tour entitlement rows"));
        assertThat(response.notes()).anyMatch(n -> n.contains("No outstation entitlement rows"));
        // Never a blanket "no rate configured for designation" style message.
        assertThat(response.notes()).noneMatch(n -> n.toLowerCase().contains("rate"));
    }

    @Test
    void catalogForPolicy_unknownPolicy_throws() {
        when(policyRepository.findById(POLICY_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.catalogForPolicy(POLICY_ID)).isInstanceOf(IllegalArgumentException.class);
    }
}
