package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegResponse;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.DocumentCategory;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDocument;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimDocument;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TravelClaimDocumentRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TA1 Journey Event Log (Step 1A) integration tests.
 * Uses Testcontainers isolated DB - never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class TravelClaimJourneyLegIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 750_000);

    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private TravelClaimRepository travelClaimRepository;
    @Autowired private TravelClaimJourneyLegRepository legRepository;
    @Autowired private TravelClaimDocumentRepository documentRepository;
    @Autowired private EmployeeDocumentRepository employeeDocumentRepository;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("TCL-D" + s, "Travel Claim Leg Test Dept " + s));
        desig = designationRepository.save(new Designation("TCL Officer " + s));
    }

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TCL" + n, "First" + n, "Last" + n,
                n + "@tcl.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFL" + n);
        e.setPanNumber("ABCTL" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private TravelClaimResponse draft(Employee emp, LocalDate tourStart, LocalDate tourEnd) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/002", LocalDate.of(2026, 2, 1), "Official tour",
                "Approved", tourStart, tourEnd, null, null);
        return claimService.createDraft(req, emp.getEmployeeCode());
    }

    /** TA3 mandatory-document gate: attaches the TOUR_PRIOR_APPROVAL (claim-level) and AIR_TICKET
     * evidence a successful submit now requires. */
    private void attachMandatoryDocuments(Long claimId, Employee emp, Long legId) {
        TravelClaim claim = travelClaimRepository.findById(claimId).orElseThrow();
        attachDocument(claim, emp, "TOUR_PRIOR_APPROVAL", null);
        if (legId != null) {
            attachDocument(claim, emp, "AIR_TICKET", legRepository.findById(legId).orElseThrow());
        }
    }

    private void attachDocument(TravelClaim claim, Employee emp, String category, TravelClaimJourneyLeg leg) {
        EmployeeDocument doc = new EmployeeDocument(emp, DocumentCategory.OTHER, "test evidence " + category,
                "test/" + UUID.randomUUID());
        doc.setMimeType("application/pdf");
        doc = employeeDocumentRepository.save(doc);
        TravelClaimDocument link = new TravelClaimDocument();
        link.setClaim(claim);
        link.setEmployeeDocument(doc);
        link.setCategory(category);
        link.setLeg(leg);
        link.setUploadedBy(emp);
        documentRepository.save(link);
    }

    private TravelClaimJourneyLegRequest leg(String from, String to, LocalDate date, String mode) {
        return new TravelClaimJourneyLegRequest(
                from, date, LocalTime.of(9, 0), to, date, LocalTime.of(18, 0), mode, "Economy", null, "TICKET", BigDecimal.valueOf(1000),
                null, null, null, false, null, false, null, "Tour", null,
                null, null, null, null, false, null);
    }

    private TravelClaimJourneyLegRequest legWithException(String from, String to, LocalDate date, String reason) {
        return new TravelClaimJourneyLegRequest(
                from, date, LocalTime.of(9, 0), to, date, LocalTime.of(18, 0), "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(1000),
                null, null, null, false, null, true, reason, "Tour", null,
                null, null, null, null, false, null);
    }

    // ---- Add / chronology ---------------------------------------------------------

    @Test
    void addLeg_singleLeg_succeeds() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));

        List<TravelClaimJourneyLegResponse> legs = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR"));
        assertThat(legs).hasSize(1);
        assertThat(legs.get(0).journeyMode()).isEqualTo("AIR");
    }

    @Test
    void addLeg_rejectsDateEarlierThanPreviousLeg() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 5), "AIR"));

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Chandigarh", LocalDate.of(2026, 3, 1), "RAIL")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("chronological");
    }

    @Test
    void addLeg_arrivalBeforeDeparture_blocked() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));
        TravelClaimJourneyLegRequest bad = new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 5), null, "Delhi", LocalDate.of(2026, 3, 1), null,
                "AIR", "Economy", null, "TICKET", BigDecimal.valueOf(1000),
                null, null, null, false, null, false, null, "Tour", null,
                null, null, null, null, false, null);

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(), bad))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("arrival date cannot be before");
    }

    // ---- Tour-period validation -----------------------------------------------------

    @Test
    void addLeg_outsideTourPeriod_blockedWithoutException() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 2, 15), "AIR")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("approved tour period");
    }

    @Test
    void addLeg_outsideTourPeriod_allowedWithAuthorisedException() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));

        List<TravelClaimJourneyLegResponse> legs = legService.addLeg(app.id(), emp.getEmployeeCode(),
                legWithException("Kolkata", "Delhi", LocalDate.of(2026, 2, 15), "Pre-tour travel authorised by HOD"));
        assertThat(legs).hasSize(1);
        assertThat(legs.get(0).outOfTourException()).isTrue();
    }

    @Test
    void addLeg_officeArrangedZeroFare_requiresReason() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));
        TravelClaimJourneyLegRequest noReason = new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, null, BigDecimal.ZERO,
                null, null, null, true, null, false, null, "Tour", null,
                null, null, null, null, false, null);

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(), noReason))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("office-arranged travel or a zero/non-reimbursable fare");
    }

    // ---- Ownership / editability guards ----------------------------------------

    @Test
    void addLeg_rejectedForNonOwner() {
        Employee owner = freshEmployee();
        Employee other = freshEmployee();
        var app = draft(owner, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));

        assertThatThrownBy(() -> legService.addLeg(app.id(), other.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong");
    }

    @Test
    void addLeg_rejectedOnceClaimSubmitted() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));
        var legs = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR"));
        attachMandatoryDocuments(app.id(), emp, legs.get(0).id());
        claimService.submit(app.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        assertThatThrownBy(() -> legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Mumbai", LocalDate.of(2026, 3, 2), "RAIL")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }

    // ---- Remove + claim summary sync ---------------------------------------------

    @Test
    void removeLeg_syncsClaimSummaryFromRemainingLegs() {
        Employee emp = freshEmployee();
        var app = draft(emp, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));
        legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Kolkata", "Delhi", LocalDate.of(2026, 3, 1), "AIR"));
        var afterSecond = legService.addLeg(app.id(), emp.getEmployeeCode(),
                leg("Delhi", "Shimla", LocalDate.of(2026, 3, 2), "RAIL"));
        Long firstLegId = afterSecond.get(0).id();

        legService.removeLeg(app.id(), firstLegId, emp.getEmployeeCode());

        var updated = claimService.getClaim(app.id());
        assertThat(updated.fromStation()).isEqualTo("Delhi");
        assertThat(updated.toStation()).isEqualTo("Shimla");
    }
}
