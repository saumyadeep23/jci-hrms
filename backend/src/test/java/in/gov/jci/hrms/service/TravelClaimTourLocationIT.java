package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimCityLookupResponse;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayRequest;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.dto.TravelClaimTourLocationRequest;
import in.gov.jci.hrms.dto.TravelClaimTourLocationResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V215 Tour Locations integration tests: the canonical city picker (cityId/cityName/stateCode/
 * tadaCityClass), claim-scoped and active-only resolution when linking a leg/stay, location reuse
 * across multiple legs/stays, and the deletion-blocked-when-referenced guard.
 * Uses Testcontainers isolated DB - never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class TravelClaimTourLocationIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 860_000);

    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private TravelClaimOvernightStayService stayService;
    @Autowired private TravelClaimTourLocationService tourLocationService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("TCT-D" + s, "Tour Location Test Dept " + s));
        desig = designationRepository.save(new Designation("TCT Officer " + s));
    }

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TCT" + n, "First" + n, "Last" + n,
                n + "@tct.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFT" + n);
        e.setPanNumber("ABCTT" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private TravelClaimResponse draft(Employee emp) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/LOC", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10), null, null);
        return claimService.createDraft(req, emp.getEmployeeCode());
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

    private void addOneLeg(TravelClaimResponse app, Employee emp) {
        legService.addLeg(app.id(), emp.getEmployeeCode(), new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                "OUTSTATION", null, null, null, false, null));
    }

    // ---- City lookup ----------------------------------------------------------------

    @Test
    void listCities_returnsXAndNonXClassification() {
        Employee emp = freshEmployee();
        Integer delhiId = seedCity("X", "Delhi");
        Integer jaipurId = seedCity("Y", "Jaipur");

        List<TravelClaimCityLookupResponse> cities = tourLocationService.listCities();

        assertThat(cities).anySatisfy(c -> {
            if (c.cityId().equals(delhiId)) assertThat(c.tadaCityClass()).isEqualTo("X_CITY");
        });
        assertThat(cities).filteredOn(c -> c.cityId().equals(jaipurId))
                .allSatisfy(c -> assertThat(c.tadaCityClass()).isEqualTo("OTHERS"));
    }

    // ---- Add / reuse -----------------------------------------------------------------

    @Test
    void addLocation_thenLinkToLegAndStay_bothCarrySameLocationId() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        Integer cityId = seedCity("X", "Delhi");
        TravelClaimTourLocationResponse location = tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, LocalDate.of(2026, 3, 1).atStartOfDay()));

        var legs = legService.addLeg(app.id(), emp.getEmployeeCode(), new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                "OUTSTATION", null, null, null, false, location.id()));
        var stays = stayService.addStay(app.id(), emp.getEmployeeCode(), new TravelClaimOvernightStayRequest(
                LocalDate.of(2026, 3, 1), "Delhi", "Hotel Test",
                LocalDate.of(2026, 3, 1).atTime(20, 0), LocalDate.of(2026, 3, 2).atTime(9, 0),
                1, "HOTEL", "INTIM-1", false, null, null, null, null, location.id()));

        assertThat(legs.get(0).tourLocationId()).isEqualTo(location.id());
        assertThat(stays.get(0).tourLocationId()).isEqualTo(location.id());
    }

    @Test
    void addLocation_unknownCityId_rejected() {
        Employee emp = freshEmployee();
        var app = draft(emp);

        assertThatThrownBy(() -> tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(999_999, LocalDate.of(2026, 3, 1).atStartOfDay())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not configured in city_categories");
    }

    // ---- Claim-scoped, active-only resolution -----------------------------------------

    @Test
    void addLeg_withTourLocationFromAnotherClaim_rejected() {
        Employee emp = freshEmployee();
        var appOne = draft(emp);
        var appTwo = draft(emp);
        Integer cityId = seedCity("X", "Delhi");
        TravelClaimTourLocationResponse locationOnClaimOne = tourLocationService.add(
                appOne.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, LocalDate.of(2026, 3, 1).atStartOfDay()));

        assertThatThrownBy(() -> legService.addLeg(appTwo.id(), emp.getEmployeeCode(), new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                "OUTSTATION", null, null, null, false, locationOnClaimOne.id())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not a valid active location");
    }

    @Test
    void addLeg_manuallySuppliedCityCategory_rejected() {
        Employee emp = freshEmployee();
        var app = draft(emp);

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(), new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                "OUTSTATION", null, null, "OTHERS", false, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("derived from the linked Tour Location");
    }

    @Test
    void addStay_withoutTourLocationId_rejected() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        LocalDate date = LocalDate.of(2026, 3, 2);

        assertThatThrownBy(() -> stayService.addStay(app.id(), emp.getEmployeeCode(), new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test", date.atTime(20, 0), date.plusDays(1).atTime(9, 0),
                1, "HOTEL", "INTIM-1", false, null, null, null, null, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("requires a linked Tour Location");
    }

    // ---- Deletion blocked when referenced ----------------------------------------------

    @Test
    void removeLocation_blockedWhenReferencedByLeg() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        Integer cityId = seedCity("X", "Delhi");
        TravelClaimTourLocationResponse location = tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, LocalDate.of(2026, 3, 1).atStartOfDay()));
        legService.addLeg(app.id(), emp.getEmployeeCode(), new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                "OUTSTATION", null, null, null, false, location.id()));

        assertThatThrownBy(() -> tourLocationService.remove(app.id(), location.id(), emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("linked to");
    }

    @Test
    void removeLocation_blockedWhenReferencedByStay() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        Integer cityId = seedCity("X", "Delhi");
        LocalDate date = LocalDate.of(2026, 3, 2);
        TravelClaimTourLocationResponse location = tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, date.atStartOfDay()));
        stayService.addStay(app.id(), emp.getEmployeeCode(), new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test", date.atTime(20, 0), date.plusDays(1).atTime(9, 0),
                1, "HOTEL", "INTIM-1", false, null, null, null, null, location.id()));

        assertThatThrownBy(() -> tourLocationService.remove(app.id(), location.id(), emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("linked to");
    }

    @Test
    void removeLocation_succeedsWhenUnreferenced() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        Integer cityId = seedCity("X", "Delhi");
        TravelClaimTourLocationResponse location = tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, LocalDate.of(2026, 3, 1).atStartOfDay()));

        tourLocationService.remove(app.id(), location.id(), emp.getEmployeeCode());

        assertThat(tourLocationService.list(app.id(), emp.getEmployeeCode())).isEmpty();
    }

    @Test
    void addLeg_withDeactivatedLocation_rejected() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        Integer cityId = seedCity("X", "Delhi");
        TravelClaimTourLocationResponse location = tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, LocalDate.of(2026, 3, 1).atStartOfDay()));
        tourLocationService.remove(app.id(), location.id(), emp.getEmployeeCode());

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(), new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                "OUTSTATION", null, null, null, false, location.id())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not a valid active location");
    }
    @Test
    void otherDestinationPersistsAndLinksToOvernightStayWithoutMasterCity() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        Integer referenceCityId = seedCity("Y", "Reference Town");
        String state = jdbcTemplate.queryForObject("SELECT state_code FROM city_categories WHERE city_id = ?", String.class, referenceCityId);
        var location = tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(null, LocalDateTime.of(2026, 3, 1, 13, 0), state, " Siliguri ", "OTHERS"));
        assertThat(jdbcTemplate.queryForObject("SELECT city_id FROM travel_claim_tour_locations WHERE id = ?", Integer.class, location.id())).isNull();
        assertThat(tourLocationService.list(app.id(), emp.getEmployeeCode())).anySatisfy(saved -> {
            assertThat(saved.cityId()).isNull();
            assertThat(saved.cityName()).isEqualTo("Siliguri");
            assertThat(saved.stateCode()).isEqualTo(state);
            assertThat(saved.tadaCityClass()).isEqualTo("OTHERS");
        });
        LocalDate date = LocalDate.of(2026, 3, 2);
        stayService.addStay(app.id(), emp.getEmployeeCode(), new TravelClaimOvernightStayRequest(
                date, "Siliguri", "Hotel Test", date.atTime(20, 0), date.plusDays(1).atTime(9, 0),
                1, "HOTEL", "INTIM-OTHER", false, null, null, null, null, location.id()));
        assertThatThrownBy(() -> tourLocationService.remove(app.id(), location.id(), emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("linked to");
    }

}
