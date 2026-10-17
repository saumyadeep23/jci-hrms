package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcApplicationRequest;
import in.gov.jci.hrms.dto.LtcApplicationResponse;
import in.gov.jci.hrms.dto.LtcJourneyLegRequest;
import in.gov.jci.hrms.dto.LtcJourneyLegResponse;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Multi-modal journey-leg integration tests (§2/§3 of the LTC correction spec).
 * Uses Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class LtcJourneyLegIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 900_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate EVAL_DATE = LocalDate.of(2026, 1, 1);

    @Autowired private LtcApplicationService applicationService;
    @Autowired private LtcJourneyLegService legService;
    @Autowired private LtcEntitlementService entitlementService;
    @Autowired private LtcEntitlementLedgerRepository entitlementRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private EmployeeAddressRepository addressRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private GradeScaleMasterRepository gradeRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Environment env;

    private Department dept;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("LTCJL-D" + s, "LTC Leg Test Dept " + s));

        // Test-only authoritative TA/DA configuration for BLC-C: RAIL/CONVENTIONAL + AIR/STANDARD.
        // ROAD is deliberately left unseeded — no authoritative road entitlement config exists.
        jdbc.update("INSERT INTO tada_policy(policy_code,policy_name,office_order_no,office_order_date,effective_from,status) VALUES ('JCI_TADA_2017','Test policy','TEST/ORDER','2017-04-17','2017-04-01','ACTIVE') ON CONFLICT (policy_code) DO NOTHING");
        jdbc.update("INSERT INTO tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) SELECT p.id,g.id,'RAIL','CONVENTIONAL',true,'RAIL_AC_1','AC First' FROM tada_policy p CROSS JOIN grade_scale_master g WHERE p.policy_code='JCI_TADA_2017' AND g.scale_code='BLC-C' ON CONFLICT (policy_id,grade_scale_id,journey_mode,travel_category) DO NOTHING");
        jdbc.update("INSERT INTO tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) SELECT p.id,g.id,'AIR','STANDARD',true,'AIR_ECONOMY','Economy' FROM tada_policy p CROSS JOIN grade_scale_master g WHERE p.policy_code='JCI_TADA_2017' AND g.scale_code='BLC-C' ON CONFLICT (policy_id,grade_scale_id,journey_mode,travel_category) DO NOTHING");
        jdbc.update("INSERT INTO tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) SELECT p.id,g.id,'RAIL','CHAIR_CAR',true,'RAIL_CC','Chair Car' FROM tada_policy p CROSS JOIN grade_scale_master g WHERE p.policy_code='JCI_TADA_2017' AND g.scale_code='BLC-C' ON CONFLICT (policy_id,grade_scale_id,journey_mode,travel_category) DO NOTHING");
    }

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ---- Fixtures -------------------------------------------------------------

    /** Employee with the seeded BLC-C grade scale — TA/DA resolves for AIR/RAIL. */
    private Employee blcCEmployee(String tag) {
        GradeScaleMaster blcC = gradeRepository.findByScaleCode("BLC-C")
                .orElseThrow(() -> new IllegalStateException("BLC-C grade scale required (V48/V173.1)"));
        int n = SEQ.incrementAndGet();
        Designation d = new Designation("LTCJL Officer " + n);
        d.setGradeScale(blcC);
        Designation saved = designationRepository.save(d);

        Employee e = new Employee("LTCJL" + n, "First" + n, "Last" + n,
                n + tag + "@jl.test", LocalDate.of(2000, 1, 1), dept, saved);
        e.setCpfAcNo("CPFJL" + n);
        e.setPanNumber(String.format("JLSCL%04dA", n % 10000));
        return employeeRepository.save(e);
    }

    private LtcEntitlementLedger availableEntitlement(Employee emp) {
        addressRepository.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "123 Test St", "Patna", "Patna", "Bihar", "800001"));
        entitlementService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        entitlementService.generateOrRefresh(emp.getId(), EVAL_DATE);
        entitlementService.setClock(Clock.system(IST));
        return entitlementRepository.findByEmployee_IdOrderByOriginalValidityStartAsc(emp.getId())
                .stream().filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE).findFirst()
                .orElseThrow(() -> new IllegalStateException("No AVAILABLE entitlement for test setup"));
    }

    private LtcApplicationResponse draft(Employee emp, LtcEntitlementLedger ent) {
        LtcApplicationRequest req = new LtcApplicationRequest(
                ent.getId(), null, null, null, null, null, null, null, null, null, "Multi-leg LTC", null, null);
        return applicationService.createDraft(req, emp.getEmployeeCode());
    }

    private LtcJourneyLegRequest leg(String from, String to, LocalDate date, String mode, String category) {
        return new LtcJourneyLegRequest(from, to, date, mode, category);
    }

    // ---- tc_jl01: single-leg trip resolves -------------------------------------

    @Test
    void tc_jl01_singleLegTrip_resolves() {
        Employee emp = blcCEmployee("JL01");
        var app = draft(emp, availableEntitlement(emp));

        var legs = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR", "STANDARD"));

        assertThat(legs).hasSize(1);
        assertThat(legs.get(0).resolvable()).isTrue();
        assertThat(legs.get(0).resolutionState()).isEqualTo("RESOLVED");
        assertThat(legs.get(0).resolvedClassCode()).isEqualTo("AIR_ECONOMY");
    }

    // ---- tc_jl02: AIR + RAIL legs, each independently resolved -----------------

    @Test
    void tc_jl02_airPlusRail_bothLegsIndependentlyResolved() {
        Employee emp = blcCEmployee("JL02");
        var app = draft(emp, availableEntitlement(emp));

        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR", "STANDARD"));
        var legs = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Chandigarh", LocalDate.of(2026, 3, 2), "RAIL", "CHAIR_CAR"));

        assertThat(legs).hasSize(2);
        assertThat(legs.get(0).journeyMode()).isEqualTo("AIR");
        assertThat(legs.get(0).resolvable()).isTrue();
        assertThat(legs.get(1).journeyMode()).isEqualTo("RAIL");
        assertThat(legs.get(1).travelCategory()).isEqualTo("CHAIR_CAR");
        assertThat(legs.get(1).resolvable()).isTrue();
    }

    // ---- tc_jl03: AIR + RAIL + ROAD — ROAD fails closed (no config, no invented data) ----

    @Test
    void tc_jl03_airPlusRailPlusRoad_roadNotConfigured_failsClosedWithoutInventingData() {
        Employee emp = blcCEmployee("JL03");
        var app = draft(emp, availableEntitlement(emp));

        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR", "STANDARD"));
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Chandigarh", LocalDate.of(2026, 3, 2), "RAIL", "CHAIR_CAR"));
        var legs = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Chandigarh", "Shimla", LocalDate.of(2026, 3, 3), "ROAD", "STANDARD"));

        assertThat(legs).hasSize(3);
        var roadLeg = legs.get(2);
        assertThat(roadLeg.journeyMode()).isEqualTo("ROAD");
        assertThat(roadLeg.resolvable()).isFalse();
        // A policy exists (test fixture) but no ROAD row is configured for any grade —
        // fail-closed as UNRESOLVED, same contract as any other unconfigured mode/category.
        assertThat(roadLeg.resolutionState()).isEqualTo("UNRESOLVED");
        // The other legs are unaffected by ROAD's lack of configuration.
        assertThat(legs.get(0).resolvable()).isTrue();
        assertThat(legs.get(1).resolvable()).isTrue();
    }

    // ---- tc_jl04: RAIL/CONVENTIONAL and RAIL/CHAIR_CAR may coexist -------------

    @Test
    void tc_jl04_railConventionalAndChairCar_mayCoexist() {
        Employee emp = blcCEmployee("JL04");
        var app = draft(emp, availableEntitlement(emp));

        var legs1 = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("A", "B", LocalDate.of(2026, 3, 1), "RAIL", "CONVENTIONAL"));
        var legs2 = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("B", "C", LocalDate.of(2026, 3, 2), "RAIL", "CHAIR_CAR"));

        assertThat(legs2).hasSize(2);
        assertThat(legs2.get(0).travelCategory()).isEqualTo("CONVENTIONAL");
        assertThat(legs2.get(0).resolvedClassCode()).isEqualTo("RAIL_AC_1");
        assertThat(legs2.get(1).travelCategory()).isEqualTo("CHAIR_CAR");
        assertThat(legs2.get(1).resolvedClassCode()).isEqualTo("RAIL_CC");
    }

    // ---- tc_jl05/06: changing one leg never re-resolves or overwrites another -----

    @Test
    void tc_jl05_06_changingOneLeg_doesNotOverwriteAnother() {
        Employee emp = blcCEmployee("JL05");
        var app = draft(emp, availableEntitlement(emp));

        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR", "STANDARD"));
        var afterSecond = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Chandigarh", LocalDate.of(2026, 3, 2), "RAIL", "CHAIR_CAR"));
        Long firstLegId = afterSecond.get(0).id();
        Long secondLegId = afterSecond.get(1).id();
        var firstBefore = afterSecond.get(0);

        // Update the second leg only
        var afterUpdate = legService.updateLeg(app.id(), secondLegId, emp.getEmployeeCode(),
                leg("Delhi", "Chandigarh", LocalDate.of(2026, 3, 2), "RAIL", "CONVENTIONAL"));

        var firstAfter = afterUpdate.stream().filter(l -> l.id().equals(firstLegId)).findFirst().orElseThrow();
        var secondAfter = afterUpdate.stream().filter(l -> l.id().equals(secondLegId)).findFirst().orElseThrow();

        // First leg entirely untouched
        assertThat(firstAfter.resolvedClassCode()).isEqualTo(firstBefore.resolvedClassCode());
        assertThat(firstAfter.journeyMode()).isEqualTo("AIR");
        // Second leg reflects the new category and re-resolved class
        assertThat(secondAfter.travelCategory()).isEqualTo("CONVENTIONAL");
        assertThat(secondAfter.resolvedClassCode()).isEqualTo("RAIL_AC_1");
    }

    // ---- Chronological ordering -------------------------------------------------

    @Test
    void addLeg_rejectsDateEarlierThanPreviousLeg() {
        Employee emp = blcCEmployee("JLCHRONO");
        var app = draft(emp, availableEntitlement(emp));
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 5), "AIR", "STANDARD"));

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Chandigarh", LocalDate.of(2026, 3, 1), "RAIL", "CHAIR_CAR")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("chronological");
    }

    // ---- Remove leg + application summary sync ---------------------------------

    @Test
    void removeLeg_resequencesSummaryFromRemainingLegs() {
        Employee emp = blcCEmployee("JLREM");
        var app = draft(emp, availableEntitlement(emp));
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR", "STANDARD"));
        var afterSecond = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Shimla", LocalDate.of(2026, 3, 2), "RAIL", "CHAIR_CAR"));
        Long firstLegId = afterSecond.get(0).id();

        var remaining = legService.removeLeg(app.id(), firstLegId, emp.getEmployeeCode());
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).fromPlace()).isEqualTo("Delhi");

        var updatedApp = applicationService.getApplication(app.id());
        assertThat(updatedApp.journeyFrom()).isEqualTo("Delhi");
        assertThat(updatedApp.journeyTo()).isEqualTo("Shimla");
        assertThat(updatedApp.journeyMode()).isEqualTo("RAIL");
    }

    // ---- Multi-modal summary: journeyMode becomes MULTI_MODAL -------------------

    @Test
    void multipleModes_applicationSummaryBecomesMultiModal() {
        Employee emp = blcCEmployee("JLMM");
        var app = draft(emp, availableEntitlement(emp));
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR", "STANDARD"));
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Chandigarh", LocalDate.of(2026, 3, 2), "RAIL", "CHAIR_CAR"));

        var updatedApp = applicationService.getApplication(app.id());
        assertThat(updatedApp.journeyMode()).isEqualTo("MULTI_MODAL");
        assertThat(updatedApp.journeyFrom()).isEqualTo("Kolkata");
        assertThat(updatedApp.journeyTo()).isEqualTo("Chandigarh");
    }

    // ---- Reorder --------------------------------------------------------------

    @Test
    void reorderLegs_acceptsChronologicallyValidNewOrder() {
        Employee emp = blcCEmployee("JLORD");
        var app = draft(emp, availableEntitlement(emp));
        var l1 = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("A", "B", LocalDate.of(2026, 3, 1), "AIR", "STANDARD")).get(0);
        var afterSecond = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("B", "C", LocalDate.of(2026, 3, 1), "RAIL", "CHAIR_CAR"));
        var l2 = afterSecond.get(1);

        // Same-day legs: swapping order is chronologically valid (dates equal)
        var reordered = legService.reorderLegs(app.id(), emp.getEmployeeCode(), List.of(l2.id(), l1.id()));
        assertThat(reordered.get(0).id()).isEqualTo(l2.id());
        assertThat(reordered.get(0).sequenceNo()).isEqualTo(1);
        assertThat(reordered.get(1).id()).isEqualTo(l1.id());
        assertThat(reordered.get(1).sequenceNo()).isEqualTo(2);
    }

    @Test
    void reorderLegs_rejectsNonChronologicalOrder() {
        Employee emp = blcCEmployee("JLORD2");
        var app = draft(emp, availableEntitlement(emp));
        var l1 = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("A", "B", LocalDate.of(2026, 3, 1), "AIR", "STANDARD")).get(0);
        var afterSecond = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("B", "C", LocalDate.of(2026, 3, 5), "RAIL", "CHAIR_CAR"));
        var l2 = afterSecond.get(1);

        assertThatThrownBy(() -> legService.reorderLegs(app.id(), emp.getEmployeeCode(), List.of(l2.id(), l1.id())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not chronological");
    }

    // ---- Ownership / editability guards ----------------------------------------

    @Test
    void addLeg_rejectedForNonOwner() {
        Employee owner = blcCEmployee("JLOWN");
        Employee other = blcCEmployee("JLOTHER");
        var app = draft(owner, availableEntitlement(owner));

        assertThatThrownBy(() -> legService.addLeg(app.id(), other.getEmployeeCode(),
                leg("A", "B", LocalDate.of(2026, 3, 1), "AIR", "STANDARD")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong");
    }

    @Test
    void addLeg_rejectedOnceApplicationIsSubmitted() {
        Employee emp = blcCEmployee("JLSUB");
        var ent = availableEntitlement(emp);
        var app = draft(emp, ent);
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("A", "B", LocalDate.of(2026, 3, 1), "AIR", "STANDARD"));

        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        applicationService.submit(app.id(), emp.getEmployeeCode(), java.util.UUID.randomUUID().toString());

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("B", "C", LocalDate.of(2026, 3, 2), "RAIL", "CHAIR_CAR")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }
}
