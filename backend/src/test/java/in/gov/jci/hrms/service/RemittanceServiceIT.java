package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Payments &amp; Remittance Workspace - core safety-property tests for {@link RemittanceService}/
 * {@link RemittancePostingService}. Uses the Testcontainers isolated DB - never touches operational
 * jcihrms. Not an exhaustive test matrix (see the approved plan's §14 for the full list) - these
 * cover the properties the plan review rounds specifically flagged: duplicate allocation, maker !=
 * authorizer, happy-path write-back, and late/conflicting outcome freezing.
 */
@SpringBootTest
@Transactional
class RemittanceServiceIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 800_000);

    @Autowired private RemittanceService remittanceService;
    @Autowired private RemittancePostingService postingService;
    @Autowired private ClaimSupplementaryBillService claimSupplementaryBillService;
    @Autowired private ClaimSupplementaryBillRepository claimSupplementaryBillRepository;
    @Autowired private RemittanceItemRepository remittanceItemRepository;
    @Autowired private RemittanceDuplicatePaymentExceptionRepository exceptionRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private EmployeeBankAccountRepository bankAccountRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("RS-D" + s, "Remittance Test Dept " + s));
        desig = designationRepository.save(new Designation("Remittance Officer " + s));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("RS" + tag + n, "First" + n, "Last" + n,
                n + "@remit.test", java.time.LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFRS" + n);
        e.setPanNumber("ABCRS" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private void withBankAccount(Employee payee) {
        bankAccountRepository.save(new EmployeeBankAccount(payee, "Test Bank", "Test Branch",
                "ACC" + payee.getId() + "000", "TEST0001234"));
    }

    private ClaimSupplementaryBill freshVerifiedBill(Employee payee, Employee maker, BigDecimal amount) {
        withBankAccount(payee);
        ClaimSupplementaryBill bill = claimSupplementaryBillService.createFor(
                ClaimSupplementaryBill.TADA_REIMBURSEMENT, payee.getId(), "RS-REF-" + payee.getId(), payee, amount, maker);
        return claimSupplementaryBillService.verifyPayee(bill.getId(), maker.getId());
    }

    @Test
    void addItem_twice_forSameLiability_secondThrows() {
        Employee maker = freshEmployee("MK");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(1000));

        RemittanceBatch batch1 = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        remittanceService.addItem(batch1.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());

        RemittanceBatch batch2 = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        assertThatThrownBy(() -> remittanceService.addItem(batch2.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("REMITTANCE_SOURCE_ALREADY_ALLOCATED");
    }

    @Test
    void authorize_byTheBatchsOwnMaker_throwsFinancialApprovalConflict_evenThoughPermissionIsNotTheGuard() {
        Employee maker = freshEmployee("MK");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(1000));

        RemittanceBatch batch = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        remittanceService.addItem(batch.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch.getId(), maker.getId());

        assertThatThrownBy(() -> remittanceService.authorize(batch.getId(), maker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("FINANCIAL_APPROVAL_CONFLICT");
    }

    @Test
    void happyPath_claimSupplementaryBill_authorizeBankSubmitReconcile_endsUpPaidAndWritesBackToTheBill() {
        Employee maker = freshEmployee("MK");
        Employee authorizer = freshEmployee("AU");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(2500));

        RemittanceBatch batch = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item = remittanceService.addItem(batch.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch.getId(), maker.getId());
        remittanceService.authorize(batch.getId(), authorizer.getId());
        remittanceService.recordBankSubmission(batch.getId(), "ADVICE-1", authorizer.getId());

        RemittanceItem afterOutcome = remittanceService.recordOutcome(item.getId(), RemittanceOutcome.SUCCESS,
                "BANKREF-1", "BANK-STATEMENT-LINE-1", null, authorizer.getId());
        assertThat(afterOutcome.getStatus()).isEqualTo(RemittanceItemStatus.PAID);

        RemittanceItem afterPosting = postingService.triggerPosting(item.getId(), authorizer.getId());
        assertThat(afterPosting.getPostingStatus()).isEqualTo(RemittancePostingStatus.POSTED);

        ClaimSupplementaryBill reloaded = claimSupplementaryBillRepository.findById(bill.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ClaimSupplementaryBill.Status.PAID);
        assertThat(reloaded.getPaymentReference()).isEqualTo("BANKREF-1");
    }

    @Test
    void lateConflictingOutcome_afterFinalizedFailure_opensExceptionAndFreezesTheItem() {
        Employee maker = freshEmployee("MK");
        Employee authorizer = freshEmployee("AU");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(1500));

        RemittanceBatch batch = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item = remittanceService.addItem(batch.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch.getId(), maker.getId());
        remittanceService.authorize(batch.getId(), authorizer.getId());
        remittanceService.recordBankSubmission(batch.getId(), "ADVICE-2", authorizer.getId());

        RemittanceItem afterFailure = remittanceService.recordOutcome(item.getId(), RemittanceOutcome.FAILURE,
                null, "BANK-REJECT-1", "insufficient beneficiary details", authorizer.getId());
        assertThat(afterFailure.getStatus()).isEqualTo(RemittanceItemStatus.FAILED);

        // A late, conflicting SUCCESS against the SAME (already-finalized-FAILURE) attempt must freeze
        // the item WITHOUT replacing its confirmed status - FAILED stands, nothing is silently flipped to PAID.
        RemittanceItem afterLateConflict = remittanceService.recordOutcome(item.getId(), RemittanceOutcome.SUCCESS,
                "BANKREF-LATE", "LATE-BANK-STATEMENT-LINE", "late reconciliation file", authorizer.getId());
        assertThat(afterLateConflict.getStatus()).isEqualTo(RemittanceItemStatus.FAILED);
        assertThat(afterLateConflict.isUnderInvestigation()).isTrue();
        assertThat(exceptionRepository.existsBySourceTypeAndSourceIdAndStatus(
                RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), RemittanceExceptionStatus.OPEN)).isTrue();

        assertThatThrownBy(() -> remittanceService.resubmit(item.getId(), authorizer.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("REMITTANCE_LIABILITY_UNDER_INVESTIGATION");
        assertThatThrownBy(() -> remittanceService.releaseAllocation(item.getId(), authorizer.getId(), "abandon"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("REMITTANCE_LIABILITY_UNDER_INVESTIGATION");
    }

    @Test
    void duplicatePaymentException_freezesTheWholeLiability_evenANewlyRecreatedAllocationAfterRelease() {
        Employee maker = freshEmployee("MK");
        Employee authorizer = freshEmployee("AU");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(1200));

        // First allocation: fails cleanly (evidence-backed, all attempts finalized) and is released.
        RemittanceBatch batch1 = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item1 = remittanceService.addItem(batch1.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch1.getId(), maker.getId());
        remittanceService.authorize(batch1.getId(), authorizer.getId());
        remittanceService.recordBankSubmission(batch1.getId(), "ADVICE-R1", authorizer.getId());
        remittanceService.recordOutcome(item1.getId(), RemittanceOutcome.FAILURE, null, "BANK-REJECT-R1", "bad IFSC", authorizer.getId());
        remittanceService.releaseAllocation(item1.getId(), authorizer.getId(), "abandoning this attempt");

        // Second allocation for the SAME liability, created fresh after the release - reaches SUBMITTED.
        RemittanceBatch batch2 = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item2 = remittanceService.addItem(batch2.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch2.getId(), maker.getId());
        remittanceService.authorize(batch2.getId(), authorizer.getId());
        remittanceService.recordBankSubmission(batch2.getId(), "ADVICE-R2", authorizer.getId());

        // A late, conflicting SUCCESS arrives against the OLD (released, already-FAILED) item1's attempt.
        remittanceService.recordOutcome(item1.getId(), RemittanceOutcome.SUCCESS, "BANKREF-LATE-R1", "LATE-STATEMENT-LINE", "late file", authorizer.getId());

        // The freeze must cover item2 as well, even though the late event never named it directly.
        RemittanceItem item2Reloaded = remittanceItemRepository.findById(item2.getId()).orElseThrow();
        assertThat(item2Reloaded.isUnderInvestigation()).isTrue();
        assertThat(item2Reloaded.getStatus()).isEqualTo(RemittanceItemStatus.SUBMITTED);
        // A fresh SUCCESS arriving for item2 while frozen is recorded (never dropped) but does NOT
        // finalize it to PAID - the freeze routes it to the frozen/no-op path, not a normal finalize.
        RemittanceItem item2AfterFrozenOutcome = remittanceService.recordOutcome(item2.getId(), RemittanceOutcome.SUCCESS,
                "BANKREF-R2", "STATEMENT-R2", null, authorizer.getId());
        assertThat(item2AfterFrozenOutcome.getStatus()).isEqualTo(RemittanceItemStatus.SUBMITTED);

        // A brand-new THIRD allocation attempt for this liability is blocked outright while frozen.
        RemittanceBatch batch3 = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        assertThatThrownBy(() -> remittanceService.addItem(batch3.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("REMITTANCE_SOURCE_ALREADY_ALLOCATED"); // item2's allocation is still RESERVED (release is itself blocked while frozen)
        assertThatThrownBy(() -> remittanceService.releaseAllocation(item2.getId(), authorizer.getId(), "try to escape the freeze"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("REMITTANCE_LIABILITY_UNDER_INVESTIGATION");
    }

    @Test
    void release_preSubmission_succeeds_butAfterBankSubmission_isRefused() {
        Employee maker = freshEmployee("MK");
        Employee authorizer = freshEmployee("AU");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(900));

        RemittanceBatch batch = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item = remittanceService.addItem(batch.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());

        // ALLOCATED, never submitted - release is permitted.
        remittanceService.releaseAllocation(item.getId(), maker.getId(), "withdrawn before submission");
        assertThat(remittanceItemRepository.findById(item.getId()).orElseThrow().getStatus()).isEqualTo(RemittanceItemStatus.CANCELLED);

        // A brand-new allocation for the SAME liability is now permitted again.
        RemittanceBatch batch2 = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item2 = remittanceService.addItem(batch2.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch2.getId(), maker.getId());
        remittanceService.authorize(batch2.getId(), authorizer.getId());
        remittanceService.recordBankSubmission(batch2.getId(), "ADVICE-3", authorizer.getId());

        assertThatThrownBy(() -> remittanceService.releaseAllocation(item2.getId(), authorizer.getId(), "attempt to escape"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("REMITTANCE_ALLOCATION_NOT_RELEASABLE");
    }

    private PayrollBatch freshFinanceApprovedBatch() {
        int n = SEQ.incrementAndGet();
        PayrollBatch batch = new PayrollBatch("PB-" + n, 3, 2026, "2025-26");
        batch.setStatus(PayrollBatchStatus.FINANCE_APPROVED);
        return payrollBatchRepository.save(batch);
    }

    private PayrollMonthlyRecord freshRecord(PayrollBatch batch, Employee employee, BigDecimal netAmount, boolean salaryHeld) {
        PayrollMonthlyRecord r = new PayrollMonthlyRecord(batch, employee, employee.getEmployeeCode(), 3, 2026, "LOC1", "DESG1", "A", "IDA", 31);
        r.setNetAmount(netAmount);
        r.setSalaryHeld(salaryHeld);
        return payrollMonthlyRecordRepository.save(r);
    }

    @Test
    void payrollCompletion_excludesHeldZeroAndNegativeNet_andPostsExactlyOnce_onlyAfterEveryPayableRecordConfirmsPaid() {
        PayrollBatch batch = freshFinanceApprovedBatch();
        Employee payable1 = freshEmployee("P1");
        Employee payable2 = freshEmployee("P2");
        Employee held = freshEmployee("HL");
        Employee zero = freshEmployee("ZR");
        Employee negative = freshEmployee("NG");
        withBankAccount(payable1);
        withBankAccount(payable2);

        PayrollMonthlyRecord r1 = freshRecord(batch, payable1, BigDecimal.valueOf(5000), false);
        PayrollMonthlyRecord r2 = freshRecord(batch, payable2, BigDecimal.valueOf(4000), false);
        freshRecord(batch, held, BigDecimal.valueOf(3000), true);       // salaryHeld - excluded
        freshRecord(batch, zero, BigDecimal.ZERO, false);               // zero net - excluded
        freshRecord(batch, negative, BigDecimal.valueOf(-500), false);  // negative net - excluded

        Employee maker = freshEmployee("MK");
        Employee authorizer = freshEmployee("AU");

        RemittanceBatch rb = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item1 = remittanceService.addItem(rb.getId(), RemittanceItem.PAYROLL_NET, r1.getTranId(), maker.getId());
        RemittanceItem item2 = remittanceService.addItem(rb.getId(), RemittanceItem.PAYROLL_NET, r2.getTranId(), maker.getId());
        remittanceService.submitForAuthorization(rb.getId(), maker.getId());
        remittanceService.authorize(rb.getId(), authorizer.getId());
        remittanceService.recordBankSubmission(rb.getId(), "PAYROLL-ADVICE-1", authorizer.getId());

        // Only ONE of the two payable records confirms PAID so far - the held/zero/negative records
        // were never even candidates, but the batch must still wait for item2.
        remittanceService.recordOutcome(item1.getId(), RemittanceOutcome.SUCCESS, "PAYREF-1", "STMT-1", null, authorizer.getId());
        postingService.triggerPosting(item1.getId(), authorizer.getId());
        assertThat(payrollBatchRepository.findById(batch.getId()).orElseThrow().getStatus()).isEqualTo(PayrollBatchStatus.FINANCE_APPROVED);
        assertThat(remittanceItemRepository.findById(item1.getId()).orElseThrow().getPostingStatus()).isEqualTo(RemittancePostingStatus.POSTED);

        // Second (and last) payable record confirms PAID - exactly now does the whole-batch CPF/disburse fire.
        remittanceService.recordOutcome(item2.getId(), RemittanceOutcome.SUCCESS, "PAYREF-2", "STMT-2", null, authorizer.getId());
        postingService.triggerPosting(item2.getId(), authorizer.getId());
        assertThat(payrollBatchRepository.findById(batch.getId()).orElseThrow().getStatus()).isEqualTo(PayrollBatchStatus.DISBURSED);

        // Exactly-once: re-triggering posting on an already-POSTED item is a safe no-op, not a second disburse().
        RemittanceItem item2AfterRetry = postingService.triggerPosting(item2.getId(), authorizer.getId());
        assertThat(item2AfterRetry.getPostingStatus()).isEqualTo(RemittancePostingStatus.POSTED);
        assertThat(payrollBatchRepository.findById(batch.getId()).orElseThrow().getStatus()).isEqualTo(PayrollBatchStatus.DISBURSED);
    }

    @Test
    void postingFailure_doesNotRollBackTheConfirmedPaidOutcome_andIsSafelyRetryable() {
        Employee maker = freshEmployee("MK");
        Employee authorizer = freshEmployee("AU");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(777));

        RemittanceBatch batch = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item = remittanceService.addItem(batch.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch.getId(), maker.getId());
        remittanceService.authorize(batch.getId(), authorizer.getId());
        remittanceService.recordBankSubmission(batch.getId(), "ADVICE-PF", authorizer.getId());
        remittanceService.recordOutcome(item.getId(), RemittanceOutcome.SUCCESS, "PAYREF-PF", "STMT-PF", null, authorizer.getId());

        // Simulate a realistic downstream posting failure: markPaid()'s own maker != actor guard
        // (FINANCIAL_APPROVAL_CONFLICT) throws from inside postClaimSupplementaryBill() - the point
        // under test is that triggerPosting() catches it and commits a POSTING_FAILED record rather
        // than letting the exception roll back the whole transaction and lose the attempt entirely.
        RemittanceItem afterFailedPosting = postingService.triggerPosting(item.getId(), maker.getId());
        assertThat(afterFailedPosting.getStatus()).isEqualTo(RemittanceItemStatus.PAID); // confirmed payment untouched
        assertThat(afterFailedPosting.getPostingStatus()).isEqualTo(RemittancePostingStatus.POSTING_FAILED);
        assertThat(afterFailedPosting.getPostingError()).isNotBlank();

        ClaimSupplementaryBill stillAuthorized = claimSupplementaryBillRepository.findById(bill.getId()).orElseThrow();
        assertThat(stillAuthorized.getStatus()).isEqualTo(ClaimSupplementaryBill.Status.AUTHORIZED); // not yet written back

        // A retry with a valid actor succeeds and completes the write-back.
        RemittanceItem afterRetry = postingService.triggerPosting(item.getId(), authorizer.getId());
        assertThat(afterRetry.getPostingStatus()).isEqualTo(RemittancePostingStatus.POSTED);
        assertThat(claimSupplementaryBillRepository.findById(bill.getId()).orElseThrow().getStatus()).isEqualTo(ClaimSupplementaryBill.Status.PAID);
    }

    @Test
    void materialChange_afterAuthorization_isDetectedBeforeBankSubmission_andRequiresFreshAuthorization() {
        Employee maker = freshEmployee("MK");
        Employee authorizer = freshEmployee("AU");
        Employee payee = freshEmployee("PY");
        ClaimSupplementaryBill bill = freshVerifiedBill(payee, maker, BigDecimal.valueOf(2000));

        RemittanceBatch batch = remittanceService.createDraftBatch(null, RemittancePaymentMethod.NEFT, maker.getId());
        RemittanceItem item = remittanceService.addItem(batch.getId(), RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, bill.getId(), maker.getId());
        remittanceService.submitForAuthorization(batch.getId(), maker.getId());
        remittanceService.authorize(batch.getId(), authorizer.getId());

        // The payee's bank account changes AFTER authorization but before bank submission - mutating
        // the existing active-primary row in place (changing the account number bumps its @Version),
        // not inserting a second one (blocked by uq_idx_single_active_primary_bank; a real account
        // change goes through the same SCD2 archive-old/insert-new flow EmployeeBankAccountService
        // uses, which this lighter fixture doesn't need to replicate to prove the drift check fires).
        EmployeeBankAccount account = bankAccountRepository.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(payee.getId(), BankAccountStatus.ACTIVE).orElseThrow();
        account.setBankAccountNumber("CHANGED" + payee.getId());
        bankAccountRepository.saveAndFlush(account);

        assertThatThrownBy(() -> remittanceService.recordBankSubmission(batch.getId(), "ADVICE-MC", authorizer.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageStartingWith("REMITTANCE_INSTRUCTION_CHANGED_REQUIRES_REPREPARE");
        // Side-effect free: the batch is still AUTHORIZED, nothing was submitted.
        assertThat(remittanceItemRepository.findById(item.getId()).orElseThrow().getStatus()).isEqualTo(RemittanceItemStatus.AUTHORIZED);

        remittanceService.reviseItemInstruction(item.getId(), authorizer.getId());
        RemittanceBatch returned = remittanceService.returnAuthorizedBatch(batch.getId(), authorizer.getId(), "bank account changed since authorization");
        assertThat(returned.getStatus()).isEqualTo(RemittanceBatchStatus.RETURNED);
        assertThat(remittanceItemRepository.findById(item.getId()).orElseThrow().getStatus()).isEqualTo(RemittanceItemStatus.ALLOCATED);

        // Fresh maker->checker cycle against the NEW bank details succeeds cleanly.
        remittanceService.submitForAuthorization(batch.getId(), maker.getId());
        remittanceService.authorize(batch.getId(), authorizer.getId());
        RemittanceBatch submitted = remittanceService.recordBankSubmission(batch.getId(), "ADVICE-MC-2", authorizer.getId());
        assertThat(submitted.getStatus()).isEqualTo(RemittanceBatchStatus.BANK_SUBMITTED);
    }
}
