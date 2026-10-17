package in.gov.jci.hrms.service;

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
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TravelClaimDocumentRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimOvernightStayRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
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
 * TA1 employee portal service integration tests - TA/DA guided-submission claim (Step 1).
 * Uses Testcontainers isolated DB - never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class TravelClaimIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 700_000);

    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private TravelClaimRepository travelClaimRepository;
    @Autowired private TravelClaimJourneyLegRepository legRepository;
    @Autowired private TravelClaimOvernightStayRepository stayRepository;
    @Autowired private TravelClaimDocumentRepository documentRepository;
    @Autowired private EmployeeDocumentRepository employeeDocumentRepository;
    @Autowired private Environment env;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("TCA-D" + s, "Travel Claim Test Dept " + s));
        desig = designationRepository.save(new Designation("TCA Officer " + s));
    }

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ---- Fixtures -----------------------------------------------------------

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TCA" + n, "First" + n, "Last" + n,
                n + "@tca.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFT" + n);
        e.setPanNumber("ABCTC" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private TravelClaimRequest draftReq() {
        return new TravelClaimRequest(
                "OO/2026/TEST/001", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5),
                null, null);
    }

    private void addExistingStay(Long claimId) {
        TravelClaimOvernightStay stay = new TravelClaimOvernightStay();
        stay.setClaim(travelClaimRepository.findById(claimId).orElseThrow());
        stay.setSequenceNo(1);
        stay.setStayDate(LocalDate.of(2026, 3, 1));
        stay.setCityOrLocation("Kolkata");
        stay.setCheckInDateTime(LocalDate.of(2026, 3, 1).atTime(20, 0));
        stay.setCheckOutDateTime(LocalDate.of(2026, 3, 2).atTime(8, 0));
        stay.setNumberOfNights(1);
        stay.setAccommodationType("HOTEL");
        stayRepository.save(stay);
    }

    // ---- Create / update --------------------------------------------------------

    @Test
    void createDraft_status_DRAFT() {
        Employee emp = freshEmployee();
        TravelClaimResponse resp = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        assertThat(resp.status()).isEqualTo("DRAFT");
        assertThat(resp.employeeCode()).isEqualTo(emp.getEmployeeCode());
        assertThat(resp.id()).isPositive();
    }

    @Test
    void updateDraft_updatesFields() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        TravelClaimRequest update = new TravelClaimRequest(
                null, null, "Updated purpose", null, null, null, BigDecimal.valueOf(1500), "remarks");
        TravelClaimResponse updated = claimService.updateDraft(draft.id(), update, emp.getEmployeeCode());
        assertThat(updated.purpose()).isEqualTo("Updated purpose");
        assertThat(updated.advanceReceived()).isEqualByComparingTo("1500");
    }

    @Test
    void updateDraft_toLocalTour_withExistingStay_blocked() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        addExistingStay(draft.id());
        TravelClaimRequest localTour = new TravelClaimRequest(
                null, null, null, null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1),
                null, null, "LOCAL_TOUR");

        assertThatThrownBy(() -> claimService.updateDraft(draft.id(), localTour, emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("LOCAL_TOUR cannot include an overnight stay");
    }

    @Test
    void updateDraft_afterSubmit_blocked() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        var legs = legService.addLeg(draft.id(), emp.getEmployeeCode(), leg());
        attachMandatoryDocuments(draft.id(), emp, legs.get(0).id());
        claimService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        TravelClaimRequest update = new TravelClaimRequest(
                null, null, "Should fail", null, null, null, null, null);
        assertThatThrownBy(() -> claimService.updateDraft(draft.id(), update, emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }

    // ---- Ownership ----------------------------------------------------------------

    @Test
    void updateDraft_differentEmployee_blocked() {
        Employee owner = freshEmployee();
        Employee other = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), owner.getEmployeeCode());

        assertThatThrownBy(() -> claimService.updateDraft(draft.id(),
                new TravelClaimRequest(null, null, "x", null, null, null, null, null), other.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong to");
    }

    @Test
    void getMyClaims_onlyReturnsOwnClaims() {
        Employee owner = freshEmployee();
        Employee other = freshEmployee();
        claimService.createDraft(draftReq(), owner.getEmployeeCode());
        claimService.createDraft(draftReq(), other.getEmployeeCode());

        List<TravelClaimResponse> mine = claimService.getMyClaims(owner.getEmployeeCode());
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).employeeCode()).isEqualTo(owner.getEmployeeCode());
    }

    // ---- Submit validation ----------------------------------------------------------

    @Test
    void submit_missingPriorApproval_blocked() {
        Employee emp = freshEmployee();
        TravelClaimRequest noApproval = new TravelClaimRequest(
                null, null, "Official tour", null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5), null, null);
        TravelClaimResponse draft = claimService.createDraft(noApproval, emp.getEmployeeCode());
        legService.addLeg(draft.id(), emp.getEmployeeCode(), leg());

        assertThatThrownBy(() -> claimService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("priorApprovalReference");
    }

    @Test
    void submit_noJourneyLeg_blocked() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());

        assertThatThrownBy(() -> claimService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Journey Event Log");
    }

    @Test
    void submit_localTour_withHistoricalStay_blocked() {
        Employee emp = freshEmployee();
        TravelClaimRequest localTour = new TravelClaimRequest(
                "OO/2026/TEST/LOCAL", LocalDate.of(2026, 2, 1), "Local visit", "Approved",
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1), null, null, "LOCAL_TOUR");
        TravelClaimResponse draft = claimService.createDraft(localTour, emp.getEmployeeCode());
        addExistingStay(draft.id());

        assertThatThrownBy(() -> claimService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("LOCAL_TOUR cannot include an overnight stay");
    }

    @Test
    void submit_withLeg_succeeds() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        var legs = legService.addLeg(draft.id(), emp.getEmployeeCode(), leg());
        attachMandatoryDocuments(draft.id(), emp, legs.get(0).id());

        TravelClaimResponse submitted = claimService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
        assertThat(submitted.claimRef()).startsWith("TADA-CLAIM/");
    }

    @Test
    void submit_idempotent_sameKeyReturnsSameClaim() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        var legs = legService.addLeg(draft.id(), emp.getEmployeeCode(), leg());
        attachMandatoryDocuments(draft.id(), emp, legs.get(0).id());
        String key = UUID.randomUUID().toString();

        TravelClaimResponse s1 = claimService.submit(draft.id(), emp.getEmployeeCode(), key);
        TravelClaimResponse s2 = claimService.submit(draft.id(), emp.getEmployeeCode(), key);
        assertThat(s1.id()).isEqualTo(s2.id());
        assertThat(s1.claimRef()).isEqualTo(s2.claimRef());
    }

    // ---- Cancel -----------------------------------------------------------------

    @Test
    void cancel_fromDraft_succeeds() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        TravelClaimResponse cancelled = claimService.cancel(draft.id(), emp.getEmployeeCode(), "no longer needed");
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
    }

    @Test
    void cancel_alreadyCancelled_blocked() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        claimService.cancel(draft.id(), emp.getEmployeeCode(), "first cancel");

        assertThatThrownBy(() -> claimService.cancel(draft.id(), emp.getEmployeeCode(), "second cancel"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be cancelled");
    }

    // ---- Audit timeline -----------------------------------------------------------

    @Test
    void history_recordsCreateAndSubmit() {
        Employee emp = freshEmployee();
        TravelClaimResponse draft = claimService.createDraft(draftReq(), emp.getEmployeeCode());
        var legs = legService.addLeg(draft.id(), emp.getEmployeeCode(), leg());
        attachMandatoryDocuments(draft.id(), emp, legs.get(0).id());
        claimService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        var history = claimService.getHistory(draft.id());
        assertThat(history).extracting("actionType").contains("CREATE", "JOURNEY_LEG_ADD", "SUBMIT");
    }

    @Test
    void getClaim_notFound() {
        assertThatThrownBy(() -> claimService.getClaim(999_999_999L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not found");
    }

    /** TA3 mandatory-document gate: attaches the TOUR_PRIOR_APPROVAL (claim-level) and AIR_TICKET
     * (for the one AIR leg {@code leg()} adds) evidence a successful submit now requires. */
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

    private in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest leg() {
        return new in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET-1", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                null, null, null, null, false, null);
    }
}
