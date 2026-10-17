package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TravelClaimAboveCeilingDeclarationRequest;
import in.gov.jci.hrms.dto.TravelClaimAccommodationDayCalculation;
import in.gov.jci.hrms.dto.TravelClaimDayWiseDaCalculation;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegCalculation;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegResponse;
import in.gov.jci.hrms.dto.TravelClaimLocalTourDayCalculation;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayRequest;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.dto.TravelClaimRoadLocalTourDetail;
import in.gov.jci.hrms.dto.TravelClaimTourLocationRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TravelClaimCalculationSnapshotRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TA3: above-ceiling exceedance detection, declaration, and the submission gate. Bypasses TA2's
 * real policy resolver entirely (no tada_policy/entitlement fixtures) by saving a hand-crafted
 * {@link TravelClaimCalculationSnapshot} directly - this tests only {@link TravelClaimAboveCeilingService}'s
 * own claimed-vs-ceiling comparison, declaration persistence, and submission gate, consuming the
 * snapshot's detail JSON exactly the way {@code TravelClaimCalculationService} would have produced it.
 */
@SpringBootTest
@Transactional
class TravelClaimAboveCeilingServiceTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake pdf content".getBytes(StandardCharsets.US_ASCII);
    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 820_000);

    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private TravelClaimOvernightStayService stayService;
    @Autowired private TravelClaimDocumentService documentService;
    @Autowired private TravelClaimDaClaimLineService daClaimLineService;
    @Autowired private TravelClaimAboveCeilingService aboveCeilingService;
    @Autowired private TravelClaimTourLocationService tourLocationService;
    @Autowired private TravelClaimCalculationSnapshotRepository snapshotRepository;
    @Autowired private TravelClaimRepository travelClaimRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("TCX-D" + s, "Travel Claim Ceiling Test Dept " + s));
        desig = designationRepository.save(new Designation("TCX Officer " + s));
    }

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TCX" + n, "First" + n, "Last" + n,
                n + "@tcx.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFX" + n);
        e.setPanNumber("ABCTX" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private TravelClaimResponse draft(Employee emp) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/CEIL", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5),
                null, null);
        return claimService.createDraft(req, emp.getEmployeeCode());
    }

    private TravelClaimJourneyLegResponse addAirLeg(TravelClaimResponse claim, Employee emp, BigDecimal fareAmount) {
        var req = new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET-1", fareAmount,
                null, null, null, false, null, false, null, "Tour", null,
                null, null, null, null, false, null);
        return legService.addLeg(claim.id(), emp.getEmployeeCode(), req).get(0);
    }

    /** Seeds a canonical city (hra_categories/city_categories/state_master are externally-managed
     * reference tables with no application-level insert API - test-only raw-SQL seeding). */
    private Integer seedCity(String hraCode, String cityName) {
        List<Integer> existing = jdbcTemplate.queryForList(
                "SELECT category_id FROM hra_categories WHERE category_code = ?", Integer.class, hraCode);
        Integer categoryId = existing.isEmpty()
                ? jdbcTemplate.queryForObject(
                        "INSERT INTO hra_categories (category_code, base_hra_percentage, current_hra_percentage) VALUES (?, 24, 24) RETURNING category_id",
                        Integer.class, hraCode)
                : existing.get(0);
        String stateCode = "ST" + SEQ.incrementAndGet();
        jdbcTemplate.update(
                "INSERT INTO state_master (state_code, state_name, state_type) VALUES (?, ?, 'State')",
                stateCode, cityName + " State");
        return jdbcTemplate.queryForObject(
                "INSERT INTO city_categories (city_name, state_code, category_id) VALUES (?, ?, ?) RETURNING city_id",
                Integer.class, cityName, stateCode, categoryId);
    }

    private void addHotelStay(TravelClaimResponse claim, Employee emp, BigDecimal claimedAmount) {
        LocalDate date = LocalDate.of(2026, 3, 1);
        Integer cityId = seedCity("X", "Delhi");
        Long locId = tourLocationService.add(claim.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, date.atStartOfDay())).id();
        var req = new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test", date.atTime(20, 0), date.plusDays(1).atTime(9, 0),
                1, "HOTEL", "INTIM-1", false, null, null, null, claimedAmount, locId);
        stayService.addStay(claim.id(), emp.getEmployeeCode(), req);
    }

    private MockMultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, "application/pdf", PDF_BYTES);
    }

    private void attachDocument(TravelClaimResponse claim, Employee emp, String category, Long legId) {
        documentService.upload(claim.id(), emp.getEmployeeCode(), category, legId, null, pdf(category + ".pdf"));
    }

    /** Persists a hand-crafted TA2 snapshot (bypassing the real resolver) for exactly the detail JSON under test. */
    private TravelClaimCalculationSnapshot saveSnapshot(
            TravelClaimResponse claim,
            List<TravelClaimJourneyLegCalculation> journey,
            List<TravelClaimAccommodationDayCalculation> accommodation,
            List<TravelClaimDayWiseDaCalculation> dayWiseDa) throws Exception {
        TravelClaim entity = travelClaimRepository.findById(claim.id()).orElseThrow();
        TravelClaimCalculationSnapshot snap = new TravelClaimCalculationSnapshot();
        snap.setClaim(entity);
        snap.setSnapshotVersion(1);
        snap.setJourneyEligibilityDetail(objectMapper.writeValueAsString(journey));
        snap.setRoadLocalTourDetail(objectMapper.writeValueAsString(
                new TravelClaimRoadLocalTourDetail(List.of(), List.<TravelClaimLocalTourDayCalculation>of())));
        snap.setAccommodationDetail(objectMapper.writeValueAsString(accommodation));
        snap.setDayWiseDaDetail(objectMapper.writeValueAsString(dayWiseDa));
        snap.setCreatedBy("test");
        return snapshotRepository.save(snap);
    }

    // ---- Detection --------------------------------------------------------------------

    @Test
    void evaluate_detectsJourneyLegExceedance() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp, BigDecimal.valueOf(5000));
        saveSnapshot(claim,
                List.of(new TravelClaimJourneyLegCalculation(leg.id(), 1, "AIR", "STANDARD", "RESOLVED", null, 10L, "ACTUAL", BigDecimal.valueOf(3000))),
                List.of(), List.of());

        var exceedances = aboveCeilingService.evaluate(claim.id());
        assertThat(exceedances).hasSize(1);
        var e = exceedances.get(0);
        assertThat(e.componentType()).isEqualTo("JOURNEY_LEG");
        assertThat(e.legId()).isEqualTo(leg.id());
        assertThat(e.claimedAmount()).isEqualByComparingTo("5000");
        assertThat(e.ceilingAmount()).isEqualByComparingTo("3000");
        assertThat(e.declared()).isFalse();
    }

    @Test
    void evaluate_noExceedanceWhenClaimedWithinCeiling() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp, BigDecimal.valueOf(2000));
        saveSnapshot(claim,
                List.of(new TravelClaimJourneyLegCalculation(leg.id(), 1, "AIR", "STANDARD", "RESOLVED", null, 10L, "ACTUAL", BigDecimal.valueOf(3000))),
                List.of(), List.of());

        assertThat(aboveCeilingService.evaluate(claim.id())).isEmpty();
    }

    @Test
    void evaluate_ignoresNonAdmissibleItem() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp, BigDecimal.valueOf(5000));
        saveSnapshot(claim,
                List.of(new TravelClaimJourneyLegCalculation(leg.id(), 1, "AIR", "STANDARD", "NON_ADMISSIBLE", "not entitled", 10L, "ACTUAL", BigDecimal.ZERO)),
                List.of(), List.of());

        assertThat(aboveCeilingService.evaluate(claim.id())).isEmpty();
    }

    @Test
    void evaluate_detectsAccommodationExceedance_summedAcrossNightsInStay() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        addAirLeg(claim, emp, BigDecimal.valueOf(100));
        addHotelStay(claim, emp, BigDecimal.valueOf(4000));
        saveSnapshot(claim, List.of(),
                List.of(new TravelClaimAccommodationDayCalculation(
                        LocalDate.of(2026, 3, 1), "X_CITY", "RESOLVED", null, 20L, "CEILING", BigDecimal.valueOf(3000), false)),
                List.of());

        var exceedances = aboveCeilingService.evaluate(claim.id());
        assertThat(exceedances).hasSize(1);
        assertThat(exceedances.get(0).componentType()).isEqualTo("ACCOMMODATION_STAY");
        assertThat(exceedances.get(0).ceilingAmount()).isEqualByComparingTo("3000");
    }

    @Test
    void daClaimLine_detectsExceedanceAgainstCeilingBasis() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        addAirLeg(claim, emp, BigDecimal.valueOf(100));
        LocalDate tourDate = LocalDate.of(2026, 3, 2);
        saveSnapshot(claim, List.of(), List.of(),
                List.of(new TravelClaimDayWiseDaCalculation(
                        tourDate, 480L, "OUTSTATION", "X_CITY", false, null,
                        "RESOLVED", null, 30L, "ACTUAL_UP_TO_CEILING", BigDecimal.valueOf(100), null, true, BigDecimal.valueOf(500))));

        daClaimLineService.set(claim.id(), emp.getEmployeeCode(), tourDate, BigDecimal.valueOf(700));

        var exceedances = aboveCeilingService.evaluate(claim.id());
        assertThat(exceedances).hasSize(1);
        assertThat(exceedances.get(0).componentType()).isEqualTo("DA_DATE");
        assertThat(exceedances.get(0).tourDate()).isEqualTo(tourDate);
        assertThat(exceedances.get(0).claimedAmount()).isEqualByComparingTo("700");
        assertThat(exceedances.get(0).ceilingAmount()).isEqualByComparingTo("500");
    }

    @Test
    void daClaimLine_rejectedForDateNotResolvedOutstationInLatestSnapshot() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        addAirLeg(claim, emp, BigDecimal.valueOf(100));
        saveSnapshot(claim, List.of(), List.of(), List.of());

        assertThatThrownBy(() -> daClaimLineService.set(claim.id(), emp.getEmployeeCode(), LocalDate.of(2026, 3, 2), BigDecimal.valueOf(700)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not a resolved OUTSTATION");
    }

    // ---- Declaration + submission gate -------------------------------------------------

    @Test
    void declare_withoutMatchingExceedance_rejected() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp, BigDecimal.valueOf(2000));
        saveSnapshot(claim,
                List.of(new TravelClaimJourneyLegCalculation(leg.id(), 1, "AIR", "STANDARD", "RESOLVED", null, 10L, "ACTUAL", BigDecimal.valueOf(3000))),
                List.of(), List.of());
        attachDocument(claim, emp, "ABOVE_CEILING_JUSTIFICATION", null);
        var justification = documentService.list(claim.id(), emp.getEmployeeCode()).get(0);

        var req = new TravelClaimAboveCeilingDeclarationRequest("JOURNEY_LEG", leg.id(), null, null, "Approved overspend", justification.id());
        assertThatThrownBy(() -> aboveCeilingService.declare(claim.id(), emp.getEmployeeCode(), req))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("No current above-ceiling exceedance");
    }

    @Test
    void declare_thenSubmit_succeedsOnceEveryExceedanceIsDeclared() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp, BigDecimal.valueOf(5000));
        saveSnapshot(claim,
                List.of(new TravelClaimJourneyLegCalculation(leg.id(), 1, "AIR", "STANDARD", "RESOLVED", null, 10L, "ACTUAL", BigDecimal.valueOf(3000))),
                List.of(), List.of());
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null);
        attachDocument(claim, emp, "AIR_TICKET", leg.id());

        assertThatThrownBy(() -> claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Above-ceiling amounts must be declared");

        attachDocument(claim, emp, "ABOVE_CEILING_JUSTIFICATION", null);
        var justification = documentService.list(claim.id(), emp.getEmployeeCode()).stream()
                .filter(d -> "ABOVE_CEILING_JUSTIFICATION".equals(d.category()))
                .findFirst().orElseThrow();

        var declareReq = new TravelClaimAboveCeilingDeclarationRequest(
                "JOURNEY_LEG", leg.id(), null, null, "Fare exceeded due to last-minute booking, approved by HOD", justification.id());
        var declaration = aboveCeilingService.declare(claim.id(), emp.getEmployeeCode(), declareReq);
        assertThat(declaration.status()).isEqualTo("PENDING_HR_BILL_VERIFICATION");

        var submitted = claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void declare_rejectedWhenSupportingDocumentIsWrongCategory() throws Exception {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp, BigDecimal.valueOf(5000));
        saveSnapshot(claim,
                List.of(new TravelClaimJourneyLegCalculation(leg.id(), 1, "AIR", "STANDARD", "RESOLVED", null, 10L, "ACTUAL", BigDecimal.valueOf(3000))),
                List.of(), List.of());
        attachDocument(claim, emp, "OTHER", null);
        var wrongDoc = documentService.list(claim.id(), emp.getEmployeeCode()).get(0);

        var req = new TravelClaimAboveCeilingDeclarationRequest("JOURNEY_LEG", leg.id(), null, null, "reason", wrongDoc.id());
        assertThatThrownBy(() -> aboveCeilingService.declare(claim.id(), emp.getEmployeeCode(), req))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOVE_CEILING_JUSTIFICATION");
    }
}
