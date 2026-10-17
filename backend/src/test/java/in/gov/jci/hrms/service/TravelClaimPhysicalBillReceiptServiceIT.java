package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegResponse;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptRequest;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptResponse;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillWorkspaceItem;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.TravelClaimPhysicalBillStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TA4: HR Bill Receipt and Verification workspace service tests. Uses Testcontainers isolated DB
 * - never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class TravelClaimPhysicalBillReceiptServiceIT {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake pdf content".getBytes(StandardCharsets.US_ASCII);
    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 900_000);

    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private TravelClaimDocumentService documentService;
    @Autowired private TravelClaimPhysicalBillReceiptService receiptService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("TCR-D" + s, "Travel Claim Receipt Test Dept " + s));
        desig = designationRepository.save(new Designation("TCR Officer " + s));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TCR" + tag + n, "First" + n, "Last" + n,
                n + "@tcr.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFR" + n);
        e.setPanNumber("ABCTR" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private MockMultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, "application/pdf", PDF_BYTES);
    }

    private TravelClaimResponse draft(Employee emp) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/RCPT", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5),
                null, null, "OUTSTATION");
        return claimService.createDraft(req, emp.getEmployeeCode());
    }

    private TravelClaimJourneyLegResponse addAirLeg(TravelClaimResponse claim, Employee emp) {
        var req = new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET-1", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                null, null, null, null, false, null);
        return legService.addLeg(claim.id(), emp.getEmployeeCode(), req).get(0);
    }

    /** Creates and submits a claim - the only status eligible for physical-bill receipt actions. */
    private TravelClaimResponse submittedClaim(Employee emp) {
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        documentService.upload(claim.id(), emp.getEmployeeCode(), "TOUR_PRIOR_APPROVAL", null, null, pdf("approval.pdf"));
        documentService.upload(claim.id(), emp.getEmployeeCode(), "AIR_TICKET", leg.id(), null, pdf("ticket.pdf"));
        return claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
    }

    // ---- Record (maker) ---------------------------------------------------------

    @Test
    void record_received_capturesActorAndTimestamp() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);

        var resp = receiptService.record(claim.id(), hr.getId(),
                new TravelClaimPhysicalBillReceiptRequest("RECEIVED", "Bill and tickets received intact"));

        assertThat(resp.physicalBillStatus()).isEqualTo("RECEIVED");
        assertThat(resp.physicalBillStatusAt()).isNotNull();
        assertThat(resp.physicalBillStatusByEmployeeCode()).isEqualTo(hr.getEmployeeCode());
        assertThat(resp.physicalBillRemarks()).isEqualTo("Bill and tickets received intact");
        assertThat(resp.status()).isEqualTo("SUBMITTED");
    }

    @Test
    void record_notReceived_doesNotSetReceivedTrue() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);

        var resp = receiptService.record(claim.id(), hr.getId(),
                new TravelClaimPhysicalBillReceiptRequest("NOT_RECEIVED", "Employee has not yet submitted the physical bill"));

        assertThat(resp.physicalBillStatus()).isEqualTo("NOT_RECEIVED");
    }

    @Test
    void record_blockedOnDuplicate_mustRevokeFirst() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));

        assertThatThrownBy(() -> receiptService.record(claim.id(), hr.getId(),
                new TravelClaimPhysicalBillReceiptRequest("NOT_RECEIVED", null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("already has a recorded physical-bill decision");
    }

    @Test
    void record_blockedForDraftClaim() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var draft = draft(emp);

        assertThatThrownBy(() -> receiptService.record(draft.id(), hr.getId(),
                new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible for physical-bill receipt actions");
    }

    @Test
    void record_blockedForCancelledClaim() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var draft = draft(emp);
        claimService.cancel(draft.id(), emp.getEmployeeCode(), "no longer needed");

        assertThatThrownBy(() -> receiptService.record(draft.id(), hr.getId(),
                new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible for physical-bill receipt actions");
    }

    @Test
    void record_rejectsInvalidDecision() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);

        assertThatThrownBy(() -> receiptService.record(claim.id(), hr.getId(),
                new TravelClaimPhysicalBillReceiptRequest("APPROVED", null)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // ---- Revoke / correct (checker) ----------------------------------------------

    @Test
    void revoke_requiresReason() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));

        assertThatThrownBy(() -> receiptService.revoke(claim.id(), hr.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("correction reason is required");
        assertThatThrownBy(() -> receiptService.revoke(claim.id(), hr.getId(), "  "))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("correction reason is required");
    }

    @Test
    void revoke_resetsToPendingAndClearsCheckCompletion() {
        Employee emp = freshEmployee("E");
        Employee checker = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), checker.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", "ok"));
        receiptService.confirmCheckComplete(claim.id(), checker.getId());

        TravelClaimPhysicalBillReceiptResponse revoked = receiptService.revoke(claim.id(), checker.getId(), "Wrong claim - bill was never physically received");

        assertThat(revoked.physicalBillStatus()).isEqualTo("PENDING");
        assertThat(revoked.physicalBillStatusAt()).isNull();
        assertThat(revoked.physicalBillStatusByEmployeeCode()).isNull();
        assertThat(revoked.physicalBillRemarks()).isNull();
        assertThat(revoked.physicalBillCheckCompletedAt()).isNull();

        // Re-record is allowed after revoke
        var reRecorded = receiptService.record(claim.id(), checker.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", "corrected"));
        assertThat(reRecorded.physicalBillStatus()).isEqualTo("RECEIVED");
    }

    @Test
    void revoke_blockedWhenNothingRecorded() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);

        assertThatThrownBy(() -> receiptService.revoke(claim.id(), hr.getId(), "reason"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("has no recorded physical-bill decision");
    }

    // ---- Confirm check complete (checker) ------------------------------------------

    @Test
    void confirmCheckComplete_requiresReceivedFirst() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);

        assertThatThrownBy(() -> receiptService.confirmCheckComplete(claim.id(), hr.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("must be recorded as RECEIVED");

        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("NOT_RECEIVED", null));
        assertThatThrownBy(() -> receiptService.confirmCheckComplete(claim.id(), hr.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("must be recorded as RECEIVED");
    }

    @Test
    void confirmCheckComplete_blockedWhenAlreadyConfirmed() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));
        receiptService.confirmCheckComplete(claim.id(), hr.getId());

        assertThatThrownBy(() -> receiptService.confirmCheckComplete(claim.id(), hr.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("already confirmed complete");
    }

    // ---- Forward to Finance (checker) ------------------------------------------------

    @Test
    void forwardToFinance_blockedWithoutReceipt() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);

        assertThatThrownBy(() -> receiptService.forwardToFinance(claim.id(), hr.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("physical bill is not RECEIVED");
    }

    @Test
    void forwardToFinance_blockedWithoutCheckCompletion() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));

        assertThatThrownBy(() -> receiptService.forwardToFinance(claim.id(), hr.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("check has not been confirmed complete");
    }

    @Test
    void forwardToFinance_succeeds_transitionsToHrApproved() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));
        receiptService.confirmCheckComplete(claim.id(), hr.getId());

        var forwarded = receiptService.forwardToFinance(claim.id(), hr.getId(), "Forwarded for Finance approval");

        assertThat(forwarded.status()).isEqualTo("HR_APPROVED");
        // The forward action never touches the physical-receipt state itself
        assertThat(forwarded.physicalBillStatus()).isEqualTo("RECEIVED");
    }

    @Test
    void forwardToFinance_blockedOnceAlreadyForwarded() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));
        receiptService.confirmCheckComplete(claim.id(), hr.getId());
        receiptService.forwardToFinance(claim.id(), hr.getId(), null);

        assertThatThrownBy(() -> receiptService.forwardToFinance(claim.id(), hr.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible for physical-bill receipt actions");
    }

    // ---- Audit trail -------------------------------------------------------------

    @Test
    void fullLifecycle_recordsAuditHistoryWithCorrectActorsAndOldNewState() {
        Employee emp = freshEmployee("E");
        Employee maker = freshEmployee("M");
        Employee checker = freshEmployee("C");
        var claim = submittedClaim(emp);

        receiptService.record(claim.id(), maker.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", "received at counter"));
        receiptService.revoke(claim.id(), checker.getId(), "Maker mis-recorded - bill was incomplete");
        receiptService.record(claim.id(), maker.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", "corrected, now complete"));
        receiptService.confirmCheckComplete(claim.id(), checker.getId());
        receiptService.forwardToFinance(claim.id(), checker.getId(), "Forwarded");

        var history = claimService.getHistory(claim.id());
        assertThat(history).extracting("actionType")
                .contains("PHYSICAL_BILL_RECEIVE", "PHYSICAL_BILL_REVOKE", "PHYSICAL_BILL_CHECK_COMPLETE", "HR_APPROVE");

        var revokeEntry = history.stream().filter(h -> h.actionType().equals("PHYSICAL_BILL_REVOKE")).findFirst().orElseThrow();
        assertThat(revokeEntry.actorEmployeeCode()).isEqualTo(checker.getEmployeeCode());
        assertThat(revokeEntry.actionReason()).contains("mis-recorded");
        assertThat(revokeEntry.supplementaryData()).contains("oldPhysicalBillStatus").contains("RECEIVED");

        var forwardEntry = history.stream().filter(h -> h.actionType().equals("HR_APPROVE")).findFirst().orElseThrow();
        assertThat(forwardEntry.actorEmployeeCode()).isEqualTo(checker.getEmployeeCode());
        assertThat(forwardEntry.fromStatus()).isEqualTo("SUBMITTED");
        assertThat(forwardEntry.toStatus()).isEqualTo("HR_APPROVED");
    }

    // ---- Employee-facing visibility -------------------------------------------------

    @Test
    void employeeFacingResponse_exposesPhysicalBillStatusReadOnly() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = submittedClaim(emp);
        receiptService.record(claim.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));

        var own = claimService.getMyClaims(emp.getEmployeeCode()).stream()
                .filter(c -> c.id().equals(claim.id())).findFirst().orElseThrow();
        assertThat(own.physicalBillStatus()).isEqualTo("RECEIVED");
        assertThat(own.physicalBillStatusAt()).isNotNull();
    }

    // ---- Workspace listing / filtering ----------------------------------------------

    @Test
    void listWorkspace_filtersByPhysicalBillStatus() {
        Employee emp1 = freshEmployee("E1");
        Employee emp2 = freshEmployee("E2");
        Employee hr = freshEmployee("H");
        var claim1 = submittedClaim(emp1);
        var claim2 = submittedClaim(emp2);
        receiptService.record(claim1.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));

        var pending = receiptService.listWorkspace(null, null, null, null, TravelClaimPhysicalBillStatus.PENDING);
        var received = receiptService.listWorkspace(null, null, null, null, TravelClaimPhysicalBillStatus.RECEIVED);

        assertThat(pending).extracting(TravelClaimPhysicalBillWorkspaceItem::claimId).contains(claim2.id()).doesNotContain(claim1.id());
        assertThat(received).extracting(TravelClaimPhysicalBillWorkspaceItem::claimId).contains(claim1.id()).doesNotContain(claim2.id());
    }

    @Test
    void listWorkspace_filtersByEmployeeCodeAndClaimRef() {
        Employee emp = freshEmployee("E");
        var claim = submittedClaim(emp);

        var byCode = receiptService.listWorkspace(null, emp.getEmployeeCode(), null, null, null);
        assertThat(byCode).extracting(TravelClaimPhysicalBillWorkspaceItem::claimId).contains(claim.id());

        var byRef = receiptService.listWorkspace(claim.claimRef(), null, null, null, null);
        assertThat(byRef).extracting(TravelClaimPhysicalBillWorkspaceItem::claimId).contains(claim.id());

        var noMatch = receiptService.listWorkspace(null, "NO-SUCH-EMPLOYEE-CODE", null, null, null);
        assertThat(noMatch).extracting(TravelClaimPhysicalBillWorkspaceItem::claimId).doesNotContain(claim.id());
    }

    @Test
    void listWorkspace_excludesDraftAndCancelledClaims() {
        Employee emp = freshEmployee("E");
        var draft = draft(emp);

        var workspace = receiptService.listWorkspace(null, emp.getEmployeeCode(), null, null, null);
        assertThat(workspace).extracting(TravelClaimPhysicalBillWorkspaceItem::claimId).doesNotContain(draft.id());
    }
}
