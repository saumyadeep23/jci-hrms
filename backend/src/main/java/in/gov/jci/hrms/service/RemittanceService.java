package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Payments &amp; Remittance Workspace's maker/checker state machine (see the approved plan at
 * curious-cooking-ocean.md for the full design rationale). This class owns everything up to and
 * including "this liability is confirmedly paid" (TX1) - the separate, retryable downstream write-back
 * ("posting") to the source module/CPF ledger (TX2) lives in {@link RemittancePostingService} and is
 * deliberately never called from inside this class's own transactional methods, so a downstream
 * posting failure can never roll back a confirmed bank outcome. The controller calls this class's
 * {@link #recordOutcome} and then, for a SUCCESS, {@code RemittancePostingService.triggerPosting}
 * as two separate top-level calls - never nested in one method - to avoid relying on Spring's
 * REQUIRES_NEW proxy semantics for something this safety-critical.
 */
@Service
@Transactional(readOnly = true)
public class RemittanceService {

    private final RemittanceBatchRepository batches;
    private final RemittanceAllocationRepository allocations;
    private final RemittanceItemRepository items;
    private final RemittanceItemInstructionRevisionRepository revisions;
    private final RemittanceItemAttemptRepository attempts;
    private final RemittanceItemAttemptOutcomeRepository outcomes;
    private final RemittanceDuplicatePaymentExceptionRepository exceptions;
    private final RemittanceActionRepository actions;
    private final EmployeeRepository employees;
    private final EmployeeBankAccountRepository bankAccounts;
    private final PayrollMonthlyRecordRepository payrollMonthlyRecords;
    private final ClaimSupplementaryBillRepository claimSupplementaryBills;
    private final ClaimSupplementaryBillService claimSupplementaryBillService;
    private final SupplementaryDisbursementRepository supplementaryDisbursements;
    private final SupplementaryDisbursementService supplementaryDisbursementService;
    private final TerminalSettlementBeneficiaryRepository terminalSettlementBeneficiaries;
    private final PayrollBatchRepository payrollBatches;
    private final RemittancePayrollBatchSnapshotRepository payrollBatchSnapshots;

    public RemittanceService(RemittanceBatchRepository batches, RemittanceAllocationRepository allocations,
                              RemittanceItemRepository items, RemittanceItemInstructionRevisionRepository revisions,
                              RemittanceItemAttemptRepository attempts, RemittanceItemAttemptOutcomeRepository outcomes,
                              RemittanceDuplicatePaymentExceptionRepository exceptions, RemittanceActionRepository actions,
                              EmployeeRepository employees, EmployeeBankAccountRepository bankAccounts,
                              PayrollMonthlyRecordRepository payrollMonthlyRecords,
                              ClaimSupplementaryBillRepository claimSupplementaryBills, ClaimSupplementaryBillService claimSupplementaryBillService,
                              SupplementaryDisbursementRepository supplementaryDisbursements, SupplementaryDisbursementService supplementaryDisbursementService,
                              TerminalSettlementBeneficiaryRepository terminalSettlementBeneficiaries,
                              PayrollBatchRepository payrollBatches, RemittancePayrollBatchSnapshotRepository payrollBatchSnapshots) {
        this.batches = batches;
        this.allocations = allocations;
        this.items = items;
        this.revisions = revisions;
        this.attempts = attempts;
        this.outcomes = outcomes;
        this.exceptions = exceptions;
        this.actions = actions;
        this.employees = employees;
        this.bankAccounts = bankAccounts;
        this.payrollMonthlyRecords = payrollMonthlyRecords;
        this.claimSupplementaryBills = claimSupplementaryBills;
        this.claimSupplementaryBillService = claimSupplementaryBillService;
        this.supplementaryDisbursements = supplementaryDisbursements;
        this.supplementaryDisbursementService = supplementaryDisbursementService;
        this.terminalSettlementBeneficiaries = terminalSettlementBeneficiaries;
        this.payrollBatches = payrollBatches;
        this.payrollBatchSnapshots = payrollBatchSnapshots;
    }

    // ---- source introspection -------------------------------------------------------------------

    /**
     * What a source record currently looks like, resolved fresh from its own table every time -
     * never cached. {@code eligibleForAllocation} gates a FRESH {@link #addItem} (the narrower set of
     * states a brand-new allocation may start from); {@code stillActionable} gates {@link
     * #reviseItemInstruction} on an EXISTING item (broader - also true once Remittance's own {@code
     * authorize()} call has already advanced the source past allocation-time eligibility, since that
     * is an expected, not a dead-end, state). Both are false once the source reaches a true dead end
     * (PAID/REVERSED/CANCELLED).
     */
    private record SourceState(Employee employee, BigDecimal amount, String statusName, String signature,
                                boolean eligibleForAllocation, boolean stillActionable, in.gov.jci.hrms.dto.RemittancePayeeProfile recipient) {
        SourceState(Employee employee,BigDecimal amount,String statusName,String signature,boolean eligible,boolean actionable){this(employee,amount,statusName,signature,eligible,actionable,null);}
    }

    private record BeneficiarySnapshot(Long bankAccountId, Long bankAccountVersion, String accountNo, String ifsc, String name) {}

    private SourceState loadSourceState(String sourceType, Long sourceId) {
        switch (sourceType) {
            case RemittanceItem.PAYROLL_NET -> {
                PayrollMonthlyRecord r = payrollMonthlyRecords.findById(sourceId).orElseThrow(() -> rule("PAYROLL_RECORD_NOT_FOUND"));
                boolean eligible = r.getBatch().getStatus() == PayrollBatchStatus.FINANCE_APPROVED
                        && r.getBatch().getPaymentStatus() != PayrollBatchPaymentStatus.PAID && r.getBatch().getDisbursedAt() == null
                        && r.getNetAmount().signum() > 0 && !r.isSalaryHeld();
                String signature = r.getNetAmount() + "|" + r.isSalaryHeld();
                // No Remittance-driven status progression for payroll - actionable == allocation-eligible.
                return new SourceState(r.getEmployee(), r.getNetAmount(), r.getBatch().getStatus().name(), signature, eligible, eligible);
            }
            case RemittanceItem.CLAIM_SUPPLEMENTARY_BILL -> {
                ClaimSupplementaryBill b = claimSupplementaryBills.findById(sourceId).orElseThrow(() -> rule("CLAIM_SUPPLEMENTARY_BILL_NOT_FOUND"));
                if(b.isRecipientSplit() || (b.isDeceasedPayment() && b.getParentBillId()==null))
                    throw rule("PAYMENT_REQUIRES_VERIFIED_RECIPIENT_ALLOCATION");
                if(b.getParentBillId()==null && b.getPayeeDetails()!=null && !in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.matches(b,bankAccounts.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(b.getEmployee().getId(),BankAccountStatus.ACTIVE).orElse(null)))throw rule("PAYEE_BANK_DETAILS_CHANGED_REVERIFY");
                // FAILED is eligible too (not just PENDING_AUTHORIZATION) - a fresh allocation created
                // after a clean release of an earlier, cleanly-failed attempt starts from here; a bill
                // is never re-allocatable once PAID or REVERSED/CANCELLED.
                boolean eligible = (b.getStatus() == ClaimSupplementaryBill.Status.PENDING_AUTHORIZATION
                        || b.getStatus() == ClaimSupplementaryBill.Status.FAILED) && b.isPayeeVerified();
                // Also actionable while AUTHORIZED - that's Remittance's OWN prior authorize() call
                // having advanced it, not a dead end; only PAID/REVERSED/CANCELLED are dead ends.
                boolean actionable = eligible || (b.getStatus() == ClaimSupplementaryBill.Status.AUTHORIZED && b.isPayeeVerified());
                String signature = b.getAmount() + "|" + b.getStatus() + "|" + b.getUpdatedAt()+(b.getPayeeDetails()==null?"":"|"+in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.fingerprint(b.getPayeeDetails()));
                return new SourceState(b.getEmployee(), b.getAmount(), b.getStatus().name(), signature, eligible, actionable,
                    b.getParentBillId()==null?null:in.gov.jci.hrms.dto.RemittancePayeeProfile.read(b.getPayeeDetails()));
            }
            case RemittanceItem.LEAVE_SUPPLEMENTARY_DISBURSEMENT -> {
                SupplementaryDisbursement d = supplementaryDisbursements.findById(sourceId).orElseThrow(() -> rule("SUPPLEMENTARY_DISBURSEMENT_NOT_FOUND"));
                boolean eligible = (d.getStatus() == SupplementaryDisbursement.Status.PENDING_AUTHORIZATION
                        || d.getStatus() == SupplementaryDisbursement.Status.FAILED) && d.isPayeeVerified();
                boolean actionable = eligible || (d.getStatus() == SupplementaryDisbursement.Status.AUTHORIZED && d.isPayeeVerified());
                String signature = d.getAmount() + "|" + d.getStatus() + "|" + d.getAttemptCount();
                return new SourceState(d.getEmployee(), d.getAmount(), d.getStatus().name(), signature, eligible, actionable);
            }
            case RemittanceItem.TERMINAL_SETTLEMENT_BENEFICIARY -> {
                TerminalSettlementBeneficiary ben = terminalSettlementBeneficiaries.findById(sourceId).orElseThrow(() -> rule("TERMINAL_BENEFICIARY_NOT_FOUND"));
                boolean eligible = ben.getSettlement().getStatus() == TerminalSettlementStatus.APPROVED
                        && "PENDING".equals(ben.getPaymentStatus())
                        && ben.getBankAccountNo() != null && !ben.getBankAccountNo().isBlank()
                        && ben.getBankIfsc() != null && !ben.getBankIfsc().isBlank();
                String signature = ben.getAllocatedAmount() + "|" + ben.getPaymentStatus() + "|" + ben.getBankAccountNo() + "|" + ben.getBankIfsc();
                // No Remittance-driven status progression for a terminal beneficiary - actionable == allocation-eligible.
                return new SourceState(ben.getSettlement().getEmployee(), ben.getAllocatedAmount(), ben.getPaymentStatus(), signature, eligible, eligible);
            }
            default -> throw rule("UNKNOWN_REMITTANCE_SOURCE_TYPE");
        }
    }

    private BeneficiarySnapshot loadBeneficiarySnapshot(String sourceType, Long sourceId, Employee employee) {
        if(sourceType.equals(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL)){
            var bill=claimSupplementaryBills.findById(sourceId).orElseThrow(()->rule("CLAIM_SUPPLEMENTARY_BILL_NOT_FOUND"));
            if(bill.getParentBillId()!=null){
                var recipient=in.gov.jci.hrms.dto.RemittancePayeeProfile.read(bill.getPayeeDetails());
                if(recipient==null || !recipient.complete() || recipient.hrVerifiedBy()==null || !bill.isPayeeVerified())throw rule("RECIPIENT_VERIFICATION_REQUIRED");
                return new BeneficiarySnapshot(null,null,recipient.accountNo(),recipient.ifsc(),recipient.accountHolder());
            }
            if(bill.isDeceasedPayment() || bill.isRecipientSplit())throw rule("DECEASED_EMPLOYEE_ACCOUNT_NOT_PAYABLE");
        }
        if (sourceType.equals(RemittanceItem.TERMINAL_SETTLEMENT_BENEFICIARY)) {
            TerminalSettlementBeneficiary ben = terminalSettlementBeneficiaries.findById(sourceId).orElseThrow(() -> rule("TERMINAL_BENEFICIARY_NOT_FOUND"));
            return new BeneficiarySnapshot(null, null, ben.getBankAccountNo(), ben.getBankIfsc(), ben.getBeneficiaryName());
        }
        EmployeeBankAccount account = bankAccounts.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(employee.getId(), BankAccountStatus.ACTIVE)
                .orElseThrow(() -> rule("BENEFICIARY_BANK_ACCOUNT_MISSING"));
        return new BeneficiarySnapshot(account.getId(), account.getVersion(), account.getBankAccountNumber(), account.getBankIfsc(), employee.getFullName());
    }

    // ---- batch lifecycle -------------------------------------------------------------------------

    @Transactional
    public RemittanceBatch createDraftBatch(RegionalOffice office, RemittancePaymentMethod paymentMethod, Long makerId) {
        Employee maker = actor(makerId);
        RemittanceBatch batch = new RemittanceBatch("RB-" + Instant.now().toEpochMilli(), office, paymentMethod, maker);
        return batches.save(batch);
    }

    /**
     * Idempotent on the liability: inserting the allocation row relies on {@code
     * uq_remittance_allocation_reserved} (V273) as the authoritative guard - a concurrent second
     * caller's insert fails on that constraint and is translated to a clean business error, never a
     * silent double-allocation.
     */
    @Transactional
    public RemittanceItem addItem(Long batchId, String sourceType, Long sourceId, Long makerId) {
        RemittanceBatch batch = batches.findForUpdate(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (batch.getStatus() != RemittanceBatchStatus.DRAFT) {
            throw rule("REMITTANCE_BATCH_NOT_DRAFT");
        }
        Employee maker = actor(makerId);
        if (allocations.findReserved(sourceType, sourceId).isPresent()) {
            throw rule("REMITTANCE_SOURCE_ALREADY_ALLOCATED");
        }
        if (exceptions.existsBySourceTypeAndSourceIdAndStatus(sourceType, sourceId, RemittanceExceptionStatus.OPEN)) {
            throw rule("REMITTANCE_LIABILITY_UNDER_INVESTIGATION");
        }
        SourceState state = loadSourceState(sourceType, sourceId);
        if (!state.eligibleForAllocation()) {
            throw rule("REMITTANCE_SOURCE_NOT_ELIGIBLE");
        }
        if (sourceType.equals(RemittanceItem.PAYROLL_NET)) {
            freezePayrollPopulationIfAbsent(payrollMonthlyRecords.findById(sourceId).orElseThrow(() -> rule("PAYROLL_RECORD_NOT_FOUND")).getBatch().getId(), maker);
        }
        if (batch.getOffice() != null && state.employee() != null
                && (state.employee().getRegionalOffice() == null || !state.employee().getRegionalOffice().getId().equals(batch.getOffice().getId()))) {
            throw rule("REMITTANCE_SOURCE_OFFICE_MISMATCH");
        }

        RemittanceAllocation allocation;
        try {
            allocation = allocations.saveAndFlush(new RemittanceAllocation(sourceType, sourceId));
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw rule("REMITTANCE_SOURCE_ALREADY_ALLOCATED");
        }

        RemittanceItem item = items.save(new RemittanceItem(allocation.getId(), batch, sourceType, sourceId, state.employee()));
        allocation.setItemId(item.getId());

        BeneficiarySnapshot snapshot = loadBeneficiarySnapshot(sourceType, sourceId, state.employee());
        RemittanceItemInstructionRevision revision = revisions.save(new RemittanceItemInstructionRevision(
                item.getId(), 1, state.amount(), batch.getPaymentMethod(), snapshot.bankAccountId(), snapshot.bankAccountVersion(),
                snapshot.accountNo(), snapshot.ifsc(), snapshot.name(), state.statusName(), state.signature(), maker));
        item.setCurrentRevisionId(revision.getId());

        batch.setTotalAmount(batch.getTotalAmount().add(state.amount()));
        writeAction(batch.getId(), item.getId(), "ALLOCATED", maker, null, item.getStatus().name(), null, sourceType + ":" + sourceId, null);
        return item;
    }

    @Transactional
    public void removeItem(Long itemId, Long makerId) {
        RemittanceItem item = items.findForUpdate(itemId).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        RemittanceBatch batch = batches.findForUpdate(item.getBatch().getId()).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (batch.getStatus() != RemittanceBatchStatus.DRAFT || item.getStatus() != RemittanceItemStatus.ALLOCATED) {
            throw rule("REMITTANCE_ITEM_NOT_REMOVABLE");
        }
        Employee maker = actor(makerId);
        RemittanceAllocation allocation = allocations.findForUpdate(item.getAllocationId()).orElseThrow(() -> rule("REMITTANCE_ALLOCATION_NOT_FOUND"));
        allocation.release(maker, "Removed from draft batch " + batch.getBatchNo());
        item.setStatus(RemittanceItemStatus.CANCELLED);
        batch.setTotalAmount(batch.getTotalAmount().subtract(currentRevision(item).getAmount()));
        writeAction(batch.getId(), item.getId(), "REMOVED", maker, RemittanceItemStatus.ALLOCATED.name(), RemittanceItemStatus.CANCELLED.name(), null, null, null);
    }

    @Transactional
    public RemittanceBatch submitForAuthorization(Long batchId, Long makerId) {
        RemittanceBatch batch = batches.findForUpdate(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (batch.getStatus() != RemittanceBatchStatus.DRAFT && batch.getStatus() != RemittanceBatchStatus.RETURNED) {
            throw rule("REMITTANCE_BATCH_NOT_DRAFT");
        }
        if (items.findByBatch_Id(batchId).stream().noneMatch(i -> i.getStatus() == RemittanceItemStatus.ALLOCATED)) {
            throw rule("REMITTANCE_BATCH_HAS_NO_ITEMS");
        }
        Employee maker = actor(makerId);
        if (!maker.getId().equals(batch.getMaker().getId())) {
            throw rule("ONLY_THE_PREPARING_MAKER_MAY_SUBMIT");
        }
        batch.submitForAuthorization();
        writeAction(batch.getId(), null, "SUBMITTED_FOR_AUTHORIZATION", maker, RemittanceBatchStatus.DRAFT.name(), batch.getStatus().name(), null, null, null);
        return batch;
    }

    /**
     * Pure read-only drift check - performs NO writes, so it is safe to call from inside {@link
     * #authorize} and simply throw on a positive result without risking a rollback that would
     * discard anything (there is nothing to discard). Returns the first drifted item's id, or null.
     */
    private Long detectDrift(List<RemittanceItem> liveItems) {
        for (RemittanceItem item : liveItems) {
            SourceState state = loadSourceState(item.getSourceType(), item.getSourceId());
            RemittanceItemInstructionRevision revision = currentRevision(item);
            if (!materialSignatureMatches(item.getSourceType(), state, revision)) {
                return item.getId();
            }
        }
        return null;
    }

    /**
     * Explicit, separate top-level call that records a fresh instruction revision for one drifted
     * item (forcing it back to ALLOCATED) - called by the maker/controller after {@link #authorize}
     * reports a drifted item id, never from inside {@code authorize} itself: recording the revision
     * and then throwing in the SAME transaction would roll back the very fix-up just written, which
     * is exactly the bug this split avoids (see this class's own top-level javadoc on TX1/TX2 for the
     * same reasoning applied here).
     */
    @Transactional
    public RemittanceItem reviseItemInstruction(Long itemId, Long actorId) {
        RemittanceItem item = items.findForUpdate(itemId).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        Employee actor = actor(actorId);
        SourceState state = loadSourceState(item.getSourceType(), item.getSourceId());
        RemittanceItemInstructionRevision revision = currentRevision(item);
        if (!materialSignatureMatches(item.getSourceType(), state, revision)) {
            if (!state.stillActionable()) {
                throw rule("REMITTANCE_SOURCE_NO_LONGER_ELIGIBLE");
            }
            recordRevision(item, state, revision, actor);
        }
        return item;
    }

    /**
     * Maker != authorizer (role-independent - compares employee id, covers a multi-role user), plus
     * the source's own upstream maker check (e.g. {@code ClaimSupplementaryBillService.authorize()}
     * still independently rejects that bill's own original maker) - both run, neither replaces the
     * other. Pre-submission revalidation (plan §5) is all-or-nothing and side-effect-free on failure:
     * if ANY item's material fields have drifted since allocation, authorize() throws immediately,
     * having written nothing - the maker must call {@link #reviseItemInstruction} for the reported
     * item (which commits the fix-up on its own) before authorize() is called again.
     */
    @Transactional
    public RemittanceBatch authorize(Long batchId, Long actorId) {
        RemittanceBatch batch = batches.findForUpdate(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (batch.getStatus() != RemittanceBatchStatus.SUBMITTED_FOR_AUTHORIZATION) {
            throw rule("REMITTANCE_BATCH_NOT_SUBMITTED");
        }
        if (actorId.equals(batch.getMaker().getId())) {
            throw rule("FINANCIAL_APPROVAL_CONFLICT");
        }
        Employee authorizer = actor(actorId);

        List<RemittanceItem> liveItems = items.findByBatch_Id(batchId).stream().filter(i -> i.getStatus() == RemittanceItemStatus.ALLOCATED).toList();
        Long driftedItemId = detectDrift(liveItems);
        if (driftedItemId != null) {
            throw rule("REMITTANCE_INSTRUCTION_CHANGED_REQUIRES_REPREPARE:itemId=" + driftedItemId);
        }

        for (RemittanceItem item : liveItems) {
            RemittanceItemInstructionRevision revision = currentRevision(item);
            revision.authorize(authorizer);
            if (item.getSourceType().equals(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL)) {
                claimSupplementaryBillService.authorize(item.getSourceId(), actorId);
            } else if (item.getSourceType().equals(RemittanceItem.LEAVE_SUPPLEMENTARY_DISBURSEMENT)) {
                supplementaryDisbursementService.authorize(item.getSourceId(), actorId);
            }
            // PAYROLL_NET and TERMINAL_SETTLEMENT_BENEFICIARY have no upstream "authorize" step of their own.
            item.setStatus(RemittanceItemStatus.AUTHORIZED);
            writeAction(batch.getId(), item.getId(), "AUTHORIZED", authorizer, RemittanceItemStatus.ALLOCATED.name(), RemittanceItemStatus.AUTHORIZED.name(), null, null, null);
        }
        batch.authorize(authorizer);
        writeAction(batch.getId(), null, "BATCH_AUTHORIZED", authorizer, RemittanceBatchStatus.SUBMITTED_FOR_AUTHORIZATION.name(), batch.getStatus().name(), null, null, null);
        return batch;
    }

    @Transactional
    public RemittanceBatch returnBatch(Long batchId, Long actorId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw rule("RETURN_REASON_REQUIRED");
        }
        RemittanceBatch batch = batches.findForUpdate(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (batch.getStatus() != RemittanceBatchStatus.SUBMITTED_FOR_AUTHORIZATION) {
            throw rule("REMITTANCE_BATCH_NOT_SUBMITTED");
        }
        Employee actor = actor(actorId);
        batch.returnToDraft(reason);
        writeAction(batch.getId(), null, "RETURNED", actor, RemittanceBatchStatus.SUBMITTED_FOR_AUTHORIZATION.name(), batch.getStatus().name(), reason, null, null);
        return batch;
    }

    /**
     * Returns an already-AUTHORIZED batch back to DRAFT - the explicit, human-triggered recovery path
     * for when {@link #recordBankSubmission} refuses because a material field drifted after
     * authorization (V275 correction: the plan's own §5 calls for a drift check "immediately before
     * creating a submission attempt", not just before authorization - a batch that fails that check
     * needs a way back to DRAFT, since the only prior {@code returnBatch} path required
     * SUBMITTED_FOR_AUTHORIZATION). Every AUTHORIZED item is reset to ALLOCATED so the maker can
     * review/re-submit; this never happens automatically on drift detection itself - detection only
     * ever throws, side-effect free (same reasoning as {@link #detectDrift}).
     */
    @Transactional
    public RemittanceBatch returnAuthorizedBatch(Long batchId, Long actorId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw rule("RETURN_REASON_REQUIRED");
        }
        RemittanceBatch batch = batches.findForUpdate(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (batch.getStatus() != RemittanceBatchStatus.AUTHORIZED) {
            throw rule("REMITTANCE_BATCH_NOT_AUTHORIZED");
        }
        Employee actor = actor(actorId);
        for (RemittanceItem item : items.findByBatch_Id(batchId)) {
            if (item.getStatus() == RemittanceItemStatus.AUTHORIZED) {
                item.setStatus(RemittanceItemStatus.ALLOCATED);
                writeAction(batch.getId(), item.getId(), "RETURNED_TO_DRAFT", actor, RemittanceItemStatus.AUTHORIZED.name(), RemittanceItemStatus.ALLOCATED.name(), reason, null, null);
            }
        }
        batch.returnToDraft(reason);
        writeAction(batch.getId(), null, "RETURNED", actor, RemittanceBatchStatus.AUTHORIZED.name(), batch.getStatus().name(), reason, null, null);
        return batch;
    }

    /**
     * Bank export never marks anything paid - only the item's own status (AUTHORIZED -&gt; SUBMITTED)
     * and an immutable attempt row change. Re-checks material fields against the authorized revision
     * for every item about to get its first attempt - all-or-nothing and side-effect-free on failure,
     * same as {@link #authorize}: if ANY item drifted since authorization, nothing is submitted; the
     * reported item must be fixed via {@link #reviseItemInstruction} and the whole batch sent back via
     * {@link #returnAuthorizedBatch} for fresh authorization before this is called again.
     */
    @Transactional
    public RemittanceBatch recordBankSubmission(Long batchId, String adviceReference, Long actorId) {
        RemittanceBatch batch = batches.findForUpdate(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (batch.getStatus() != RemittanceBatchStatus.AUTHORIZED) {
            throw rule("REMITTANCE_BATCH_NOT_AUTHORIZED");
        }
        Employee actor = actor(actorId);
        List<RemittanceItem> toSubmit = items.findByBatch_Id(batchId).stream().filter(i -> i.getStatus() == RemittanceItemStatus.AUTHORIZED).toList();
        Long driftedItemId = detectDrift(toSubmit);
        if (driftedItemId != null) {
            throw rule("REMITTANCE_INSTRUCTION_CHANGED_REQUIRES_REPREPARE:itemId=" + driftedItemId);
        }
        for (RemittanceItem item : toSubmit) {
            int attemptNo = attempts.countByItemId(item.getId()) + 1;
            attempts.save(new RemittanceItemAttempt(item.getId(), item.getCurrentRevisionId(), attemptNo, actor, adviceReference));
            item.setStatus(RemittanceItemStatus.SUBMITTED);
            writeAction(batch.getId(), item.getId(), "BANK_SUBMITTED", actor, RemittanceItemStatus.AUTHORIZED.name(), RemittanceItemStatus.SUBMITTED.name(), null, null, adviceReference);
        }
        batch.recordBankSubmission(actor, adviceReference);
        writeAction(batch.getId(), null, "BATCH_BANK_SUBMITTED", actor, RemittanceBatchStatus.AUTHORIZED.name(), batch.getStatus().name(), null, null, adviceReference);
        return batch;
    }

    // ---- reconciliation (TX1 only - never calls into RemittancePostingService) -------------------

    /**
     * Records a reconciliation event and, if it is the first SUCCESS/FAILURE for this attempt AND
     * the item is not already finalized or frozen some other way, finalizes the attempt and the item.
     * Any event arriving once the item is already finalized (PAID/FAILED/CANCELLED) or already
     * {@code underInvestigation} is still recorded, then checked for conflict - a different outcome,
     * or a SUCCESS against an item already settled via a different attempt, opens a {@link
     * RemittanceDuplicatePaymentException} and sets {@code underInvestigation} on every item for the
     * WHOLE liability (V275) - never overwriting the confirmed {@code status} itself. Never calls the
     * source write-back - see this class's own javadoc for why that is a separate call the controller
     * makes afterward.
     */
    @Transactional
    public RemittanceItem recordOutcome(Long itemId, RemittanceOutcome outcome, String bankReferenceConfirmed,
                                         String evidenceReference, String reason, Long actorId) {
        if (outcome != RemittanceOutcome.UNKNOWN && (evidenceReference == null || evidenceReference.isBlank())) {
            throw rule("OUTCOME_EVIDENCE_REQUIRED");
        }
        RemittanceItem item = items.findForUpdate(itemId).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        List<RemittanceItemAttempt> itemAttempts = attempts.findByItemIdOrderByAttemptNoDesc(item.getId());
        if (itemAttempts.isEmpty()) {
            throw rule("REMITTANCE_ITEM_NOT_SUBMITTED");
        }
        RemittanceItemAttempt attempt = itemAttempts.get(0);
        Employee actor = actor(actorId);

        RemittanceItemAttemptOutcome recorded = outcomes.save(new RemittanceItemAttemptOutcome(
                attempt.getId(), outcome, bankReferenceConfirmed, evidenceReference, reason, actor));

        boolean itemAlreadyTerminalOrFrozen = item.getStatus() == RemittanceItemStatus.PAID
                || item.getStatus() == RemittanceItemStatus.FAILED
                || item.getStatus() == RemittanceItemStatus.CANCELLED
                || item.isUnderInvestigation();

        if (itemAlreadyTerminalOrFrozen) {
            handlePostFinalizationEvent(item, attempt, recorded, outcome);
            return item;
        }

        if (outcome == RemittanceOutcome.UNKNOWN) {
            return item; // stays SUBMITTED - never finalizes, never permits retry
        }

        attempt.finalizeWith(recorded.getId());
        RemittanceItemStatus newStatus = outcome == RemittanceOutcome.SUCCESS ? RemittanceItemStatus.PAID : RemittanceItemStatus.FAILED;
        RemittanceItemStatus previous = item.getStatus();
        item.setStatus(newStatus);
        if (newStatus == RemittanceItemStatus.PAID) {
            item.setPostingStatus(RemittancePostingStatus.PENDING);
        } else {
            // A confirmed FAILURE's write-back to the source is low-risk (a bare status move, no money
            // movement, no ledger) and idempotent to retry as a whole, unlike PAID's - so it is done
            // HERE, in the same transaction as the outcome event itself, rather than split into a
            // separate TX2 call: without this, the bill/disbursement would stay AUTHORIZED forever,
            // permanently blocking a fresh allocation after a clean release (see RemittanceService's
            // loadSourceState()/isExpectedProgression() for the matching eligibility/drift handling).
            if (item.getSourceType().equals(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL)) {
                claimSupplementaryBillService.markFailed(item.getSourceId(), reason, actorId);
            } else if (item.getSourceType().equals(RemittanceItem.LEAVE_SUPPLEMENTARY_DISBURSEMENT)) {
                supplementaryDisbursementService.markFailed(item.getSourceId(), reason, actorId);
            }
        }
        writeAction(item.getBatch().getId(), item.getId(), "OUTCOME_FINALIZED", actor, previous.name(), newStatus.name(), reason, null, bankReferenceConfirmed);
        recomputeBatchCompletion(item.getBatch().getId());
        return item;
    }

    /**
     * Never mutates {@code status} - that is the whole point of this split (plan correction: opening
     * an investigation must not replace a confirmed PAID/FAILED fact or erase a settled amount).
     * Freezes every item ever created for this liability, not just the one the event named, so a
     * released-and-recreated allocation cannot escape the freeze either.
     */
    private void handlePostFinalizationEvent(RemittanceItem item, RemittanceItemAttempt triggeringAttempt,
                                               RemittanceItemAttemptOutcome triggeringOutcome, RemittanceOutcome outcome) {
        if (item.isUnderInvestigation()) {
            return; // already frozen; the new event is preserved (saved above), the open investigation covers it
        }
        // Idempotent ONLY when this SAME attempt was already finalized with this SAME outcome type -
        // a late event on an attempt that was never finalized before (even if it happens to agree
        // directionally with the item's current status) is ALWAYS treated as a conflict: two attempts
        // both reporting SUCCESS is exactly the duplicate-payment scenario this guard exists to catch,
        // not something that may be waved through because the outcomes happen to match.
        Long finalizedId = triggeringAttempt.getFinalizedOutcomeId();
        if (finalizedId != null) {
            RemittanceOutcome previouslyFinalizedOutcome = outcomes.findById(finalizedId)
                    .map(RemittanceItemAttemptOutcome::getOutcome).orElse(null);
            if (previouslyFinalizedOutcome == outcome) {
                return; // idempotent duplicate bank notification on the same attempt - no-op
            }
        }
        exceptions.save(new RemittanceDuplicatePaymentException(item.getId(), item.getSourceType(), item.getSourceId(),
                triggeringAttempt.getId(), triggeringOutcome.getId()));
        for (RemittanceItem sibling : items.findBySourceTypeAndSourceId(item.getSourceType(), item.getSourceId())) {
            if (!sibling.isUnderInvestigation()) {
                sibling.setUnderInvestigation(true);
            }
        }
        Employee system = triggeringOutcome.getRecordedBy();
        writeAction(item.getBatch().getId(), item.getId(), "DUPLICATE_PAYMENT_EXCEPTION_OPENED", system, item.getStatus().name(),
                item.getStatus().name(), "late/conflicting outcome after finalization - liability frozen, status preserved", null, null);
    }

    /** Resubmit with the SAME, still-matching instruction after a confirmed failure - no new maker step. A material-field drift refuses and forces re-preparation instead. */
    @Transactional
    public RemittanceItem resubmit(Long itemId, Long actorId) {
        RemittanceItem item = items.findForUpdate(itemId).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        if (item.getStatus() != RemittanceItemStatus.FAILED) {
            throw rule("REMITTANCE_ITEM_NOT_FAILED");
        }
        if (item.isUnderInvestigation() || exceptions.existsBySourceTypeAndSourceIdAndStatus(item.getSourceType(), item.getSourceId(), RemittanceExceptionStatus.OPEN)) {
            throw rule("REMITTANCE_LIABILITY_UNDER_INVESTIGATION");
        }
        Employee actor = actor(actorId);
        SourceState state = loadSourceState(item.getSourceType(), item.getSourceId());
        RemittanceItemInstructionRevision revision = currentRevision(item);
        // Read-only check, no write on a mismatch here - see reviseItemInstruction()'s own javadoc
        // for why recording the fix-up and throwing may never happen in the same transaction.
        if (!materialSignatureMatches(item.getSourceType(), state, revision)) {
            throw rule("REMITTANCE_INSTRUCTION_CHANGED_REQUIRES_REPREPARE:itemId=" + item.getId());
        }
        if (item.getSourceType().equals(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL)) {
            claimSupplementaryBillService.authorize(item.getSourceId(), actorId);
        } else if (item.getSourceType().equals(RemittanceItem.LEAVE_SUPPLEMENTARY_DISBURSEMENT)) {
            supplementaryDisbursementService.authorize(item.getSourceId(), actorId);
        }
        int attemptNo = attempts.countByItemId(item.getId()) + 1;
        attempts.save(new RemittanceItemAttempt(item.getId(), item.getCurrentRevisionId(), attemptNo, actor, null));
        item.setStatus(RemittanceItemStatus.SUBMITTED);
        writeAction(item.getBatch().getId(), item.getId(), "RESUBMITTED", actor, RemittanceItemStatus.FAILED.name(), RemittanceItemStatus.SUBMITTED.name(), null, null, null);
        return item;
    }

    /**
     * Resolving is the one place a status change may deliberately follow from investigation - but
     * only as an explicit, evidence-backed human action, and only in the DOUBLE_PAYMENT direction
     * (confirming a real payment that must now be reflected and posted). RESOLVED_SINGLE_PAYMENT
     * touches no status at all: it was never overwritten by opening the investigation (plan
     * correction), so there is nothing to restore - the confirmed fact already stands.
     */
    @Transactional
    public RemittanceDuplicatePaymentException resolveDuplicateException(Long exceptionId, RemittanceExceptionStatus resolution, Long actorId, String evidence) {
        if (resolution == RemittanceExceptionStatus.OPEN) {
            throw rule("INVALID_RESOLUTION");
        }
        if (evidence == null || evidence.isBlank()) {
            throw rule("RESOLUTION_EVIDENCE_REQUIRED");
        }
        RemittanceDuplicatePaymentException exception = exceptions.findById(exceptionId).orElseThrow(() -> rule("REMITTANCE_EXCEPTION_NOT_FOUND"));
        if (exception.getStatus() != RemittanceExceptionStatus.OPEN) {
            throw rule("REMITTANCE_EXCEPTION_ALREADY_RESOLVED");
        }
        Employee actor = actor(actorId);
        RemittanceItem item = items.findForUpdate(exception.getItemId()).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        if (!item.isUnderInvestigation()) {
            throw rule("REMITTANCE_ITEM_NOT_UNDER_INVESTIGATION");
        }
        exception.resolve(resolution, actor, evidence);

        if (resolution == RemittanceExceptionStatus.RESOLVED_DOUBLE_PAYMENT && item.getStatus() != RemittanceItemStatus.PAID) {
            // A confirmed real (second) payment - the liability must now be reflected as settled. Any
            // actual recovery of duplicated funds is tracked separately, outside this call; nothing
            // here auto-reverses or auto-recovers money.
            RemittanceItemStatus previous = item.getStatus();
            item.setStatus(RemittanceItemStatus.PAID);
            item.setPostingStatus(RemittancePostingStatus.PENDING);
            writeAction(item.getBatch().getId(), item.getId(), "DUPLICATE_PAYMENT_CONFIRMED_AS_PAID", actor, previous.name(), RemittanceItemStatus.PAID.name(), evidence, null, null);
        }

        // Clear the liability-wide freeze only if no OTHER open exception still covers it.
        if (!exceptions.existsBySourceTypeAndSourceIdAndStatus(exception.getSourceType(), exception.getSourceId(), RemittanceExceptionStatus.OPEN)) {
            for (RemittanceItem sibling : items.findBySourceTypeAndSourceId(exception.getSourceType(), exception.getSourceId())) {
                sibling.setUnderInvestigation(false);
            }
        }
        writeAction(item.getBatch().getId(), item.getId(), "DUPLICATE_PAYMENT_EXCEPTION_RESOLVED", actor, "UNDER_INVESTIGATION",
                resolution.name(), evidence, null, null);
        recomputeBatchCompletion(item.getBatch().getId());
        return exception;
    }

    /**
     * Restricted per plan §8: only from a never-submitted item, or a finalized FAILED item with
     * every attempt finalized and no open duplicate-payment exception FOR THE WHOLE LIABILITY
     * (V275 - not just this item, so a liability can't escape an open investigation by releasing one
     * allocation and creating a new one). Never reachable from SUBMITTED/UNKNOWN/PAID, and never from
     * any item while {@code underInvestigation} is set - no code path here clears that flag itself.
     */
    @Transactional
    public RemittanceAllocation releaseAllocation(Long itemId, Long actorId, String reason) {
        RemittanceItem item = items.findForUpdate(itemId).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        if (item.isUnderInvestigation() || exceptions.existsBySourceTypeAndSourceIdAndStatus(item.getSourceType(), item.getSourceId(), RemittanceExceptionStatus.OPEN)) {
            throw rule("REMITTANCE_LIABILITY_UNDER_INVESTIGATION");
        }
        boolean preSubmission = item.getStatus() == RemittanceItemStatus.ALLOCATED || item.getStatus() == RemittanceItemStatus.AUTHORIZED;
        boolean cleanlyFailed = item.getStatus() == RemittanceItemStatus.FAILED
                && !attempts.existsByItemIdAndFinalizedOutcomeIdIsNull(item.getId());
        if (!preSubmission && !cleanlyFailed) {
            throw rule("REMITTANCE_ALLOCATION_NOT_RELEASABLE");
        }
        Employee actor = actor(actorId);
        RemittanceAllocation allocation = allocations.findForUpdate(item.getAllocationId()).orElseThrow(() -> rule("REMITTANCE_ALLOCATION_NOT_FOUND"));
        allocation.release(actor, reason);
        RemittanceItemStatus previous = item.getStatus();
        item.setStatus(RemittanceItemStatus.CANCELLED);
        writeAction(item.getBatch().getId(), item.getId(), "ALLOCATION_RELEASED", actor, previous.name(), RemittanceItemStatus.CANCELLED.name(), reason, null, null);
        return allocation;
    }

    // ---- helpers ------------------------------------------------------------------------------

    /**
     * Compares BOTH axes of the payment instruction against what the current revision captured:
     * (1) the beneficiary's bank account identity (for every source type except
     * TERMINAL_SETTLEMENT_BENEFICIARY, which has no separate EmployeeBankAccount - its own bank
     * fields are already part of {@code sourceSignatureAtCapture}) - a prior revision of this method
     * never checked this at all, which would have silently let a beneficiary's bank account change
     * slip past authorization into bank submission; and (2) the source's own material fields
     * (amount/status), exactly as before.
     */
    private boolean materialSignatureMatches(String sourceType, SourceState state, RemittanceItemInstructionRevision revision) {
        if(state.recipient()!=null){
            var p=state.recipient();
            if(!java.util.Objects.equals(p.accountNo(),revision.getBeneficiaryAccountNo()) || !java.util.Objects.equals(p.ifsc(),revision.getBeneficiaryIfsc())
                    || !java.util.Objects.equals(p.accountHolder(),revision.getBeneficiaryName()) || p.hrVerifiedBy()==null) return false;
        } else if (!sourceType.equals(RemittanceItem.TERMINAL_SETTLEMENT_BENEFICIARY) && !beneficiaryBankAccountMatches(state, revision)) {
            return false;
        }
        if (sourceType.equals(RemittanceItem.PAYROLL_NET) || sourceType.equals(RemittanceItem.TERMINAL_SETTLEMENT_BENEFICIARY)) {
            return state.signature().equals(revision.getSourceSignatureAtCapture());
        }
        // CLAIM_SUPPLEMENTARY_BILL / LEAVE_SUPPLEMENTARY_DISBURSEMENT: Remittance's own prior authorize()
        // call is expected to have advanced the source's status (PENDING_AUTHORIZATION -> AUTHORIZED) -
        // that is not itself a "change"; only amount is compared once authorized, status before that.
        if (!state.amount().equals(revision.getAmount())) {
            return false;
        }
        return state.signature().equals(revision.getSourceSignatureAtCapture())
                || isExpectedProgression(revision.getSourceStatusAtCapture(), state.statusName());
    }

    private boolean beneficiaryBankAccountMatches(SourceState state, RemittanceItemInstructionRevision revision) {
        if (state.employee() == null) {
            return true;
        }
        EmployeeBankAccount current = bankAccounts.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(state.employee().getId(), BankAccountStatus.ACTIVE).orElse(null);
        Long currentId = current == null ? null : current.getId();
        Long currentVersion = current == null ? null : current.getVersion();
        return java.util.Objects.equals(currentId, revision.getBeneficiaryBankAccountId())
                && java.util.Objects.equals(currentVersion, revision.getBeneficiaryBankAccountVersion());
    }

    private boolean isExpectedProgression(String capturedStatus, String currentStatus) {
        // PENDING_AUTHORIZATION -> AUTHORIZED: Remittance's own first authorize() call.
        // FAILED -> AUTHORIZED: Remittance's own authorize() call on a fresh allocation created
        // against a bill/disbursement left FAILED by an earlier, released attempt (see
        // loadSourceState()'s own comment on why FAILED is allocation-eligible).
        return "AUTHORIZED".equals(currentStatus)
                && ("PENDING_AUTHORIZATION".equals(capturedStatus) || "FAILED".equals(capturedStatus));
    }

    private void recordRevision(RemittanceItem item, SourceState state, RemittanceItemInstructionRevision oldRevision, Employee by) {
        oldRevision.supersede();
        BeneficiarySnapshot snapshot = loadBeneficiarySnapshot(item.getSourceType(), item.getSourceId(), state.employee());
        RemittanceItemInstructionRevision newRevision = revisions.save(new RemittanceItemInstructionRevision(
                item.getId(), oldRevision.getRevisionNo() + 1, state.amount(), oldRevision.getPaymentMethod(),
                snapshot.bankAccountId(), snapshot.bankAccountVersion(), snapshot.accountNo(), snapshot.ifsc(), snapshot.name(),
                state.statusName(), state.signature(), by));
        item.setCurrentRevisionId(newRevision.getId());
        item.setStatus(RemittanceItemStatus.ALLOCATED);
        writeAction(item.getBatch().getId(), item.getId(), "INSTRUCTION_REVISED", by, null, RemittanceItemStatus.ALLOCATED.name(),
                "material instruction change detected - fresh authorization required", null, null);
    }

    private RemittanceItemInstructionRevision currentRevision(RemittanceItem item) {
        return revisions.findById(item.getCurrentRevisionId()).orElseThrow(() -> rule("REMITTANCE_REVISION_NOT_FOUND"));
    }

    private void recomputeBatchCompletion(Long batchId) {
        List<RemittanceItem> all = items.findByBatch_Id(batchId);
        boolean anyPending = all.stream().anyMatch(i -> i.getStatus() == RemittanceItemStatus.SUBMITTED);
        if (anyPending) {
            return;
        }
        boolean anyFailedOrInvestigation = all.stream().anyMatch(i -> i.getStatus() == RemittanceItemStatus.FAILED || i.getStatus() == RemittanceItemStatus.UNDER_INVESTIGATION);
        boolean anyPaid = all.stream().anyMatch(i -> i.getStatus() == RemittanceItemStatus.PAID);
        RemittanceBatch batch = batches.findById(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        if (anyFailedOrInvestigation && anyPaid) {
            batch.completeAs(RemittanceBatchStatus.PARTIALLY_COMPLETED);
        } else if (!anyFailedOrInvestigation && anyPaid) {
            batch.completeAs(RemittanceBatchStatus.COMPLETED);
        }
    }

    /**
     * Freezes the expected payable population for a PayrollBatch (plan §10) exactly once, at the
     * moment the first PAYROLL_NET item is allocated against it, under the batch's own pessimistic
     * lock ({@code PayrollBatchRepository.lockForUpdate}). Excludes {@code netAmount &lt;= 0} and
     * {@code salaryHeld} records - they require no outward payment this cycle and must never block
     * completion. Immutable once written; {@link PayrollBatchComputationService} is expected to
     * refuse a recompute while an incomplete snapshot exists for a batch (enforced there).
     */
    private void freezePayrollPopulationIfAbsent(Long payrollBatchId, Employee frozenBy) {
        if (payrollBatchSnapshots.findByPayrollBatchId(payrollBatchId).isPresent()) {
            return;
        }
        payrollBatches.lockForUpdate(payrollBatchId).orElseThrow(() -> rule("PAYROLL_BATCH_NOT_FOUND"));
        List<PayrollMonthlyRecord> eligible = payrollMonthlyRecords.findByBatch_Id(payrollBatchId).stream()
                .filter(r -> r.getNetAmount().signum() > 0 && !r.isSalaryHeld())
                .toList();
        payrollBatchSnapshots.save(new RemittancePayrollBatchSnapshot(payrollBatchId, frozenBy, eligible.size()));
        for (PayrollMonthlyRecord r : eligible) {
            payrollBatchSnapshots.insertSnapshotRecord(payrollBatchId, r.getTranId());
        }
    }

    private void writeAction(Long batchId, Long itemId, String actionType, Employee actor, String fromStatus,
                              String toStatus, String remarks, String sourceReference, String paymentReference) {
        actions.save(new RemittanceAction(batchId, itemId, actionType, actor, fromStatus, toStatus, remarks, sourceReference, paymentReference));
    }

    public Employee actor(Long id) {
        if (id == null) {
            throw rule("ACTOR_EMPLOYEE_REQUIRED");
        }
        return employees.findById(id).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));
    }

    private BusinessRuleViolationException rule(String code) {
        return new BusinessRuleViolationException(code);
    }
}
