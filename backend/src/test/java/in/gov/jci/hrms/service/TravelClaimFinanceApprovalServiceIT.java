package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegResponse;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptRequest;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.TravelClaimFinanceBillStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ClaimSupplementaryBillRepository;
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
 * TA5: Finance Bill Examination, Approval, and Payment Recording workspace service tests. Uses
 * Testcontainers isolated DB - never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class TravelClaimFinanceApprovalServiceIT {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake pdf content".getBytes(StandardCharsets.US_ASCII);
    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 700_000);

    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private TravelClaimDocumentService documentService;
    @Autowired private TravelClaimPhysicalBillReceiptService receiptService;
    @Autowired private TravelClaimFinanceApprovalService financeService;
    @Autowired private ClaimSupplementaryBillService supplementaryBillService;
    @Autowired private ClaimSupplementaryBillRepository supplementaryBillRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("TFA-D" + s, "Travel Claim Finance Test Dept " + s));
        desig = designationRepository.save(new Designation("TFA Officer " + s));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("TFA" + tag + n, "First" + n, "Last" + n,
                n + "@tfa.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFFA" + n);
        e.setPanNumber("ABCFA" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private TravelClaimResponse draft(Employee emp) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/FIN", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5),
                BigDecimal.valueOf(500), null, "OUTSTATION");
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

    /** Drives a fresh claim all the way to HR_APPROVED - the only state Finance can act on. */
    private TravelClaimResponse hrApprovedClaim(Employee emp, Employee hr) {
        var claim = draft(emp);
        var leg = addAirLeg(claim, emp);
        documentService.upload(claim.id(), emp.getEmployeeCode(), "TOUR_PRIOR_APPROVAL", null, null, pdf("approval.pdf"));
        documentService.upload(claim.id(), emp.getEmployeeCode(), "AIR_TICKET", leg.id(), null, pdf("ticket.pdf"));
        var submitted = claimService.submit(claim.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        receiptService.record(submitted.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));
        receiptService.confirmCheckComplete(submitted.id(), hr.getId());
        receiptService.forwardToFinance(submitted.id(), hr.getId(), "Forwarded for Finance approval");
        return claimService.getClaim(submitted.id());
    }

    private MockMultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, "application/pdf", PDF_BYTES);
    }

    // ---- Examine (maker + checker) -----------------------------------------------

    @Test
    void examine_setsUnderExaminationAndRecordsLatestNote() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);

        var resp = financeService.addExamination(claim.id(), finance.getId(), "Looks consistent with the snapshot");

        assertThat(resp.financeBillStatus()).isEqualTo("UNDER_EXAMINATION");
        assertThat(resp.financeExaminationNote()).isEqualTo("Looks consistent with the snapshot");
        assertThat(resp.financeBillStatusByEmployeeCode()).isEqualTo(finance.getEmployeeCode());
        // Finance examination never touches the claim's own workflow status
        assertThat(resp.status()).isEqualTo("HR_APPROVED");
    }

    @Test
    void examine_blockedBeforeHrForwards() {
        Employee emp = freshEmployee("E");
        var draft = draft(emp);
        Employee finance = freshEmployee("F");

        assertThatThrownBy(() -> financeService.addExamination(draft.id(), finance.getId(), "note"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible for Finance Bill Examination");
    }

    @Test
    void examine_blockedOnceApproved() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null);

        assertThatThrownBy(() -> financeService.addExamination(claim.id(), finance.getId(), "too late"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible for Finance Bill Examination");
    }

    // ---- Return to HR (checker only) ---------------------------------------------

    @Test
    void returnToHr_requiresReason() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);

        assertThatThrownBy(() -> financeService.returnToHr(claim.id(), finance.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("reason is required");
        assertThatThrownBy(() -> financeService.returnToHr(claim.id(), finance.getId(), "  "))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("reason is required");
    }

    @Test
    void returnToHr_setsFinanceStatusWithoutChangingClaimStatus_preservesPriorNote() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.addExamination(claim.id(), finance.getId(), "initial note");

        var returned = financeService.returnToHr(claim.id(), finance.getId(), "Claim bill total does not match snapshot total");

        assertThat(returned.financeBillStatus()).isEqualTo("RETURNED_TO_HR");
        assertThat(returned.financeReturnReason()).contains("does not match");
        assertThat(returned.status()).isEqualTo("HR_APPROVED");
        // Prior examination note is never overwritten by a return
        assertThat(returned.financeExaminationNote()).isEqualTo("initial note");
    }

    @Test
    void returnToHr_blockedWhenAlreadyReturned() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.returnToHr(claim.id(), finance.getId(), "first return");

        assertThatThrownBy(() -> financeService.returnToHr(claim.id(), finance.getId(), "second return"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("already been returned to HR");
    }

    // ---- HR re-forward -------------------------------------------------------------

    @Test
    void hrReforward_resetsToPendingExamination() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.returnToHr(claim.id(), finance.getId(), "needs correction");

        var reforwarded = financeService.hrReforward(claim.id(), hr.getId(), "Corrected and re-forwarded");

        assertThat(reforwarded.financeBillStatus()).isEqualTo("PENDING_EXAMINATION");
        assertThat(reforwarded.status()).isEqualTo("HR_APPROVED");
        // The prior return reason remains visible in the detail/audit trail
        assertThat(reforwarded.financeReturnReason()).contains("needs correction");
    }

    @Test
    void hrReforward_blockedWhenNotReturned() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        var claim = hrApprovedClaim(emp, hr);

        assertThatThrownBy(() -> financeService.hrReforward(claim.id(), hr.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("has not been returned to HR");
    }

    // ---- Approve (checker only) -----------------------------------------------------

    @Test
    void approve_requiresNonNegativeApprovedNetClaim() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);

        assertThatThrownBy(() -> financeService.approve(claim.id(), finance.getId(), null, null, null, null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("approvedNetClaim is required");
        assertThatThrownBy(() -> financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(-1), null, null, null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("approvedNetClaim is required");
    }

    @Test
    void approve_deductionRequiresReason() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);

        assertThatThrownBy(() -> financeService.approve(claim.id(), finance.getId(),
                BigDecimal.valueOf(5000), BigDecimal.valueOf(500), null, null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("reason is required whenever a deduction");
    }

    @Test
    void approve_deductionCannotExceedApprovedNetClaim() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);

        assertThatThrownBy(() -> financeService.approve(claim.id(), finance.getId(),
                BigDecimal.valueOf(1000), BigDecimal.valueOf(1500), "over-claimed advance", null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot exceed approvedNetClaim");
    }

    @Test
    void approve_blockedWhileReturnedToHr() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.returnToHr(claim.id(), finance.getId(), "needs correction");

        assertThatThrownBy(() -> financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("returned to HR");
    }

    @Test
    void approve_succeeds_transitionsStatusReconcilesNetAmountAndCreatesPaymentRecord() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);

        var approved = financeService.approve(claim.id(), finance.getId(),
                BigDecimal.valueOf(5000), BigDecimal.valueOf(500), "TA advance recovery", "Approved after verification");

        assertThat(approved.status()).isEqualTo("FINANCIALLY_APPROVED");
        assertThat(approved.financeBillStatus()).isEqualTo("APPROVED");
        assertThat(approved.financeApprovedNetClaim()).isEqualByComparingTo("5000");
        assertThat(approved.financeDeductionAmount()).isEqualByComparingTo("500");
        assertThat(approved.financeNetPayableAmount()).isEqualByComparingTo("4500");

        assertThat(approved.payment()).isNotNull();
        assertThat(approved.payment().status()).isEqualTo("PENDING_AUTHORIZATION");

        var bill = supplementaryBillRepository.findByIdempotencyKey(ClaimSupplementaryBill.TADA_REIMBURSEMENT + ":" + claim.id())
                .orElseThrow();
        assertThat(bill.getAmount()).isEqualByComparingTo("4500");
        assertThat(bill.getMaker().getId()).isEqualTo(finance.getId());

        var history = claimService.getHistory(claim.id());
        assertThat(history).extracting("actionType").contains("FINANCIAL_APPROVE", "FINANCE_PAYMENT_RECORD_CREATED");
    }

    @Test
    void approve_blockedOnceAlreadyApproved() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null);

        assertThatThrownBy(() -> financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible for Finance Bill Examination");
    }

    @Test
    void approve_createsExactlyOnePaymentRecord_noDuplicates() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null);

        long count = supplementaryBillRepository.findAll().stream()
                .filter(b -> b.getSourceType().equals(ClaimSupplementaryBill.TADA_REIMBURSEMENT) && b.getSourceId().equals(claim.id()))
                .count();
        assertThat(count).isEqualTo(1);

        // Re-creating for the same claim (as a retry of the approval hand-off would) is idempotent, never a duplicate
        var retry = supplementaryBillService.createFor(ClaimSupplementaryBill.TADA_REIMBURSEMENT, claim.id(), claim.claimRef(),
                emp, BigDecimal.valueOf(4500), finance);
        long countAfterRetry = supplementaryBillRepository.findAll().stream()
                .filter(b -> b.getSourceType().equals(ClaimSupplementaryBill.TADA_REIMBURSEMENT) && b.getSourceId().equals(claim.id()))
                .count();
        assertThat(countAfterRetry).isEqualTo(1);
        assertThat(retry.getId()).isEqualTo(
                supplementaryBillRepository.findByIdempotencyKey(ClaimSupplementaryBill.TADA_REIMBURSEMENT + ":" + claim.id())
                        .orElseThrow().getId());
    }

    // ---- Maker-checker separation on the resulting payment record -------------------

    @Test
    void financeApprover_cannotAuthorizeThePaymentTheyJustCreated() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);
        financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null);

        var bill = supplementaryBillRepository.findByIdempotencyKey(ClaimSupplementaryBill.TADA_REIMBURSEMENT + ":" + claim.id())
                .orElseThrow();

        assertThatThrownBy(() -> supplementaryBillService.authorize(bill.getId(), finance.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
    }

    @Test
    void differentFinanceOfficer_canAuthorizeAndPayTheCreatedRecord() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        Employee otherFinance = freshEmployee("F2");
        var claim = hrApprovedClaim(emp, hr);
        financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null);

        var bill = supplementaryBillRepository.findByIdempotencyKey(ClaimSupplementaryBill.TADA_REIMBURSEMENT + ":" + claim.id())
                .orElseThrow();
        supplementaryBillService.verifyPayee(bill.getId(), finance.getId());
        var authorized = supplementaryBillService.authorize(bill.getId(), otherFinance.getId());

        assertThat(authorized.getStatus().name()).isEqualTo("AUTHORIZED");
    }

    // ---- Employee-facing visibility -------------------------------------------------

    @Test
    void employeeFacingResponse_exposesFinanceStageLabel_neverInternalDetails() {
        Employee emp = freshEmployee("E");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim = hrApprovedClaim(emp, hr);

        var forwarded = claimService.getMyClaims(emp.getEmployeeCode()).stream()
                .filter(c -> c.id().equals(claim.id())).findFirst().orElseThrow();
        assertThat(forwarded.financeStageLabel()).isEqualTo("FORWARDED_TO_FINANCE");

        financeService.addExamination(claim.id(), finance.getId(), "internal note - never exposed to employee");
        var underExamination = claimService.getMyClaims(emp.getEmployeeCode()).stream()
                .filter(c -> c.id().equals(claim.id())).findFirst().orElseThrow();
        assertThat(underExamination.financeStageLabel()).isEqualTo("UNDER_FINANCE_EXAMINATION");

        financeService.approve(claim.id(), finance.getId(), BigDecimal.valueOf(4500), null, null, null);
        var approved = claimService.getMyClaims(emp.getEmployeeCode()).stream()
                .filter(c -> c.id().equals(claim.id())).findFirst().orElseThrow();
        assertThat(approved.financeStageLabel()).isEqualTo("PAYMENT_PREPARED");
    }

    // ---- Workspace listing / filtering ----------------------------------------------

    @Test
    void listWorkspace_filtersByFinanceBillStatus() {
        Employee emp1 = freshEmployee("E1");
        Employee emp2 = freshEmployee("E2");
        Employee hr = freshEmployee("H");
        Employee finance = freshEmployee("F");
        var claim1 = hrApprovedClaim(emp1, hr);
        var claim2 = hrApprovedClaim(emp2, hr);
        financeService.addExamination(claim1.id(), finance.getId(), "under review");

        var pending = financeService.listWorkspace(null, null, null, null, TravelClaimFinanceBillStatus.PENDING_EXAMINATION);
        var underExamination = financeService.listWorkspace(null, null, null, null, TravelClaimFinanceBillStatus.UNDER_EXAMINATION);

        assertThat(pending).extracting("claimId").contains(claim2.id()).doesNotContain(claim1.id());
        assertThat(underExamination).extracting("claimId").contains(claim1.id()).doesNotContain(claim2.id());
    }

    @Test
    void listWorkspace_excludesClaimsNotYetForwardedByHr() {
        Employee emp = freshEmployee("E");
        var draft = draft(emp);

        var workspace = financeService.listWorkspace(null, emp.getEmployeeCode(), null, null, null);
        assertThat(workspace).extracting("claimId").doesNotContain(draft.id());
    }
}
