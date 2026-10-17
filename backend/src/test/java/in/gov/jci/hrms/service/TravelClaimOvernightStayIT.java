package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayRequest;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayResponse;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.dto.TravelClaimTourLocationRequest;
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
 * TA1 Overnight Stay Intimation (Step 1B) integration tests.
 * Uses Testcontainers isolated DB - never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class TravelClaimOvernightStayIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 780_000);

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
        dept = departmentRepository.save(new Department("TCS-D" + s, "Travel Claim Stay Test Dept " + s));
        desig = designationRepository.save(new Designation("TCS Officer " + s));
    }

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TCS" + n, "First" + n, "Last" + n,
                n + "@tcs.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFS" + n);
        e.setPanNumber("ABCTS" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private TravelClaimResponse draft(Employee emp) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/003", LocalDate.of(2026, 2, 1), "Official tour",
                "Approved", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10), null, null);
        return claimService.createDraft(req, emp.getEmployeeCode());
    }

    private void addOneLeg(TravelClaimResponse app, Employee emp) {
        legService.addLeg(app.id(), emp.getEmployeeCode(), new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                "OUTSTATION", null, null, null, false, null));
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

    private Long location(TravelClaimResponse app, Employee emp, String hraCode, String cityName, LocalDateTime arrival) {
        Integer cityId = seedCity(hraCode, cityName);
        return tourLocationService.add(app.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, arrival)).id();
    }

    private TravelClaimOvernightStayRequest stay(LocalDate date, int nights, Long tourLocationId) {
        return new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test",
                date.atTime(20, 0), date.plusDays(nights).atTime(9, 0),
                nights, "HOTEL", "INTIM-1", false, null, null, null, null, tourLocationId);
    }

    // ---- Journey-timeline dependency ------------------------------------------------

    @Test
    void addStay_withoutAnyJourneyLeg_blocked() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        Long locId = location(app, emp, "Y", "Delhi", LocalDate.of(2026, 3, 2).atStartOfDay());

        assertThatThrownBy(() -> stayService.addStay(app.id(), emp.getEmployeeCode(), stay(LocalDate.of(2026, 3, 2), 1, locId)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Journey Event Log entry is required");
    }

    @Test
    void addStay_withJourneyLeg_succeeds() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        Long locId = location(app, emp, "Y", "Delhi", LocalDate.of(2026, 3, 2).atStartOfDay());

        List<TravelClaimOvernightStayResponse> stays = stayService.addStay(
                app.id(), emp.getEmployeeCode(), stay(LocalDate.of(2026, 3, 2), 1, locId));
        assertThat(stays).hasSize(1);
        assertThat(stays.get(0).cityOrLocation()).isEqualTo("Delhi");
    }

    // ---- Tour-period validation -----------------------------------------------------

    @Test
    void addStay_outsideTourPeriod_blockedWithoutException() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        Long locId = location(app, emp, "Y", "Delhi", LocalDate.of(2026, 2, 15).atStartOfDay());

        assertThatThrownBy(() -> stayService.addStay(app.id(), emp.getEmployeeCode(), stay(LocalDate.of(2026, 2, 15), 1, locId)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("approved tour period");
    }

    @Test
    void addStay_outsideTourPeriod_allowedWithAuthorisedException() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        LocalDate date = LocalDate.of(2026, 2, 15);
        Long locId = location(app, emp, "Y", "Delhi", date.atStartOfDay());
        TravelClaimOvernightStayRequest req = new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test", date.atTime(20, 0), date.plusDays(1).atTime(9, 0),
                1, "HOTEL", "INTIM-2", true, "Pre-tour stay authorised by HOD", null, null, null, locId);

        List<TravelClaimOvernightStayResponse> stays = stayService.addStay(app.id(), emp.getEmployeeCode(), req);
        assertThat(stays.get(0).outOfTourException()).isTrue();
    }

    // ---- Field validation -----------------------------------------------------------

    @Test
    void addStay_inconsistentNumberOfNights_blocked() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        LocalDate date = LocalDate.of(2026, 3, 2);
        Long locId = location(app, emp, "Y", "Delhi", date.atStartOfDay());
        TravelClaimOvernightStayRequest bad = new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test", date.atTime(20, 0), date.plusDays(1).atTime(9, 0),
                5, "HOTEL", null, false, null, null, null, null, locId);

        assertThatThrownBy(() -> stayService.addStay(app.id(), emp.getEmployeeCode(), bad))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not consistent");
    }

    @Test
    void addStay_checkOutBeforeCheckIn_blocked() {
        Employee emp = freshEmployee();
        var app = draft(emp);
        addOneLeg(app, emp);
        LocalDate date = LocalDate.of(2026, 3, 2);
        Long locId = location(app, emp, "Y", "Delhi", date.atStartOfDay());
        TravelClaimOvernightStayRequest bad = new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test", date.atTime(20, 0), date.atTime(9, 0),
                1, "HOTEL", null, false, null, null, null, null, locId);

        assertThatThrownBy(() -> stayService.addStay(app.id(), emp.getEmployeeCode(), bad))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("check-out must be after check-in");
    }

    // ---- Ownership ----------------------------------------------------------------

    @Test
    void addStay_rejectedForNonOwner() {
        Employee owner = freshEmployee();
        Employee other = freshEmployee();
        var app = draft(owner);
        addOneLeg(app, owner);
        Long locId = location(app, owner, "Y", "Delhi", LocalDate.of(2026, 3, 2).atStartOfDay());

        assertThatThrownBy(() -> stayService.addStay(app.id(), other.getEmployeeCode(), stay(LocalDate.of(2026, 3, 2), 1, locId)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong");
    }
}
