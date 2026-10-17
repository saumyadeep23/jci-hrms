package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegResponse;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayRequest;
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
 * TA3: document evidence linking, ownership/editable-state restriction, and the mandatory-document
 * gate at submission. Uses Testcontainers isolated DB - never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class TravelClaimDocumentIT {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake pdf content".getBytes(StandardCharsets.US_ASCII);
    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 800_000);

    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private TravelClaimOvernightStayService stayService;
    @Autowired private TravelClaimDocumentService documentService;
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
        dept = departmentRepository.save(new Department("TCD-D" + s, "Travel Claim Doc Test Dept " + s));
        desig = designationRepository.save(new Designation("TCD Officer " + s));
    }

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TCD" + n, "First" + n, "Last" + n,
                n + "@tcd.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFD" + n);
        e.setPanNumber("ABCTD" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private TravelClaimResponse draft(Employee emp) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/DOC", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5),
                null, null);
        return claimService.createDraft(req, emp.getEmployeeCode());
    }

    private MockMultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, "application/pdf", PDF_BYTES);
    }

    private TravelClaimJourneyLegResponse addAirLeg(TravelClaimResponse claim, Employee emp) {
        var req = new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET-1", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                null, null, null, null, false, null);
        return legService.addLeg(claim.id(), emp.getEmployeeCode(), req).get(0);
    }

    private TravelClaimJourneyLegResponse addRoadLeg(
            TravelClaimResponse claim, Employee emp, boolean officeArranged, boolean selfVehicle, String roadVehicleType, BigDecimal fareAmount) {
        String reason = (officeArranged || fareAmount == null || fareAmount.signum() == 0) ? "No employee reimbursement" : null;
        var req = new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "ROAD", null, BigDecimal.valueOf(20), null, fareAmount,
                null, null, null, officeArranged, reason, false, null, "Tour", null,
                null, null, roadVehicleType, null, selfVehicle, null);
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

    private Long location(TravelClaimResponse claim, Employee emp, LocalDateTime arrival) {
        Integer cityId = seedCity("Y", "Delhi");
        return tourLocationService.add(claim.id(), emp.getEmployeeCode(),
                new TravelClaimTourLocationRequest(cityId, arrival)).id();
    }

    private void addHotelStay(TravelClaimResponse claim, Employee emp, String accommodationType) {
        LocalDate date = LocalDate.of(2026, 3, 1);
        Long locId = location(claim, emp, date.atStartOfDay());
        var req = new TravelClaimOvernightStayRequest(
                date, "Delhi", "Hotel Test", date.atTime(20, 0), date.plusDays(1).atTime(9, 0),
                1, accommodationType, "INTIM-1", false, null, null, null, null, locId);
        stayService.addStay(claim.id(), emp.getEmployeeCode(), req);
    }

    private void attachDocument(TravelClaimResponse claim, Employee emp, String category, Long legId, Long stayId) {
        documentService.upload(claim.id(), emp.getEmployeeCode(), category, legId, stayId, pdf(category + ".pdf"));
    }

    // ---- Ownership / editable-state --------------------------------------------------

    @Test
    void upload_rejectedForNonOwner() {
        Employee owner = freshEmployee();
        Employee other = freshEmployee();
        var claim = draft(owner);

        assertThatThrownBy(() -> documentService.upload(
                claim.id(), other.getEmployeeCode(), "TOUR_PRIOR_APPROVAL", null, null, pdf("x.pdf")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong");
    }

    @Test
    void upload_rejectedOnceSubmitted() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);
        attachDocument(claim, emp, "AIR_TICKET", leg.id(), null);
        claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        assertThatThrownBy(() -> documentService.upload(
                claim.id(), emp.getEmployeeCode(), "OTHER", null, null, pdf("late.pdf")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }

    @Test
    void remove_rejectedOnceSubmitted() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);
        var ticket = documentService.upload(claim.id(), emp.getEmployeeCode(), "AIR_TICKET", leg.id(), null, pdf("t.pdf"));
        claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        assertThatThrownBy(() -> documentService.remove(claim.id(), ticket.id(), emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }

    @Test
    void list_isAllowedRegardlessOfStatus() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);
        attachDocument(claim, emp, "AIR_TICKET", leg.id(), null);
        claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        List<?> docs = documentService.list(claim.id(), emp.getEmployeeCode());
        assertThat(docs).hasSize(2);
    }

    // ---- Mandatory-document gate ------------------------------------------------------

    @Test
    void submit_blockedWhenPriorApprovalEvidenceMissing() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        attachDocument(claim, emp, "AIR_TICKET", leg.id(), null);

        assertThatThrownBy(() -> claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("prior approval");
    }

    @Test
    void submit_blockedWhenAirTicketMissing() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        addAirLeg(claim, emp);
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);

        assertThatThrownBy(() -> claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Air ticket");
    }

    @Test
    void submit_succeedsWithAllMandatoryDocuments() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);
        attachDocument(claim, emp, "AIR_TICKET", leg.id(), null);

        var submitted = claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void submit_roadLeg_officeArranged_exemptFromTicketEvidence() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        addRoadLeg(claim, emp, true, false, "TAXI", null);
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);

        var submitted = claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void submit_roadLeg_selfVehicleMileageClaim_exemptFromTicketEvidence() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        addRoadLeg(claim, emp, false, true, "OWN_CAR", null);
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);

        var submitted = claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void submit_roadLeg_hiredTransport_requiresTicketEvidence() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        addRoadLeg(claim, emp, false, false, "TAXI", BigDecimal.valueOf(300));
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);

        assertThatThrownBy(() -> claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Road ticket");
    }

    @Test
    void submit_blockedWhenAccommodationBillMissing() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        addHotelStay(claim, emp, "HOTEL");
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);
        attachDocument(claim, emp, "AIR_TICKET", leg.id(), null);

        assertThatThrownBy(() -> claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Accommodation bill");
    }

    @Test
    void submit_officialAccommodation_exemptFromBillEvidence() {
        Employee emp = freshEmployee();
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        addHotelStay(claim, emp, "OFFICIAL_ACCOMMODATION");
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null, null);
        attachDocument(claim, emp, "AIR_TICKET", leg.id(), null);

        var submitted = claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
    }
}
