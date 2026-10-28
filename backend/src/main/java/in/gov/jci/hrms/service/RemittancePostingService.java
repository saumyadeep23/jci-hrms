package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * The separate, retryable downstream write-back (plan §9.4) - called by the controller as its OWN
 * top-level transaction, strictly after {@link RemittanceService#recordOutcome} has already
 * committed a SUCCESS. Never called from inside {@code RemittanceService}'s own transactional
 * methods: a failure here must never be able to roll back the confirmed bank outcome already
 * recorded there. Every exception thrown by a downstream call is caught HERE and committed as
 * {@code POSTING_FAILED} with the error recorded - this method never lets an exception propagate and
 * roll back its own transaction, since that would silently lose the "posting failed" record itself.
 */
@Service
public class RemittancePostingService {

    private static final Logger log = LoggerFactory.getLogger(RemittancePostingService.class);

    private final RemittanceItemRepository items;
    private final RemittanceItemAttemptRepository attempts;
    private final RemittanceItemAttemptOutcomeRepository outcomes;
    private final RemittanceActionRepository actions;
    private final EmployeeRepository employees;
    private final PayrollMonthlyRecordRepository payrollMonthlyRecords;
    private final PayrollBatchRepository payrollBatches;
    private final RemittancePayrollBatchSnapshotRepository payrollBatchSnapshots;
    private final ClaimSupplementaryBillService claimSupplementaryBillService;
    private final SupplementaryDisbursementService supplementaryDisbursementService;
    private final TerminalSettlementBeneficiaryRepository terminalSettlementBeneficiaries;
    private final TerminalSettlementService terminalSettlementService;
    private final CpfLedgerSyncService cpfLedgerSyncService;

    public RemittancePostingService(RemittanceItemRepository items, RemittanceItemAttemptRepository attempts,
                                     RemittanceItemAttemptOutcomeRepository outcomes, RemittanceActionRepository actions,
                                     EmployeeRepository employees, PayrollMonthlyRecordRepository payrollMonthlyRecords,
                                     PayrollBatchRepository payrollBatches, RemittancePayrollBatchSnapshotRepository payrollBatchSnapshots,
                                     ClaimSupplementaryBillService claimSupplementaryBillService,
                                     SupplementaryDisbursementService supplementaryDisbursementService,
                                     TerminalSettlementBeneficiaryRepository terminalSettlementBeneficiaries,
                                     TerminalSettlementService terminalSettlementService,
                                     CpfLedgerSyncService cpfLedgerSyncService) {
        this.items = items;
        this.attempts = attempts;
        this.outcomes = outcomes;
        this.actions = actions;
        this.employees = employees;
        this.payrollMonthlyRecords = payrollMonthlyRecords;
        this.payrollBatches = payrollBatches;
        this.payrollBatchSnapshots = payrollBatchSnapshots;
        this.claimSupplementaryBillService = claimSupplementaryBillService;
        this.supplementaryDisbursementService = supplementaryDisbursementService;
        this.terminalSettlementBeneficiaries = terminalSettlementBeneficiaries;
        this.terminalSettlementService = terminalSettlementService;
        this.cpfLedgerSyncService = cpfLedgerSyncService;
    }

    /** Idempotent and safe to call repeatedly (initial attempt or an explicit operator retry) - only acts on an item already finalized PAID. */
    @Transactional
    public RemittanceItem triggerPosting(Long itemId, Long actorId) {
        RemittanceItem item = items.findForUpdate(itemId).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        if (item.getStatus() != RemittanceItemStatus.PAID) {
            throw rule("REMITTANCE_ITEM_NOT_PAID");
        }
        if (item.isUnderInvestigation()) {
            // status is PAID but currently disputed (a conflicting outcome arrived after finalization,
            // plan correction V275) - posting is frozen until a human resolves the exception.
            throw rule("REMITTANCE_LIABILITY_UNDER_INVESTIGATION");
        }
        if (item.getPostingStatus() == RemittancePostingStatus.POSTED) {
            return item; // idempotent no-op
        }
        Employee actor = actor(actorId);
        String reference = finalizedBankReference(item);
        try {
            switch (item.getSourceType()) {
                case RemittanceItem.CLAIM_SUPPLEMENTARY_BILL -> postClaimSupplementaryBill(item, reference, actorId);
                case RemittanceItem.LEAVE_SUPPLEMENTARY_DISBURSEMENT -> postLeaveSupplementaryDisbursement(item, reference, actorId);
                case RemittanceItem.TERMINAL_SETTLEMENT_BENEFICIARY -> postTerminalSettlementBeneficiary(item, reference, actor);
                case RemittanceItem.PAYROLL_NET -> postPayrollNet(item, reference, actor);
                default -> throw rule("UNKNOWN_REMITTANCE_SOURCE_TYPE");
            }
            item.setPostingStatus(RemittancePostingStatus.POSTED);
            item.setPostingError(null);
            actions.save(new RemittanceAction(item.getBatch().getId(), item.getId(), "POSTING_SUCCEEDED", actor,
                    RemittancePostingStatus.PENDING.name(), RemittancePostingStatus.POSTED.name(), null, item.getSourceType() + ":" + item.getSourceId(), reference));
        } catch (RuntimeException e) {
            item.incrementPostingAttempts();
            item.setPostingStatus(RemittancePostingStatus.POSTING_FAILED);
            item.setPostingError(e.getMessage());
            actions.save(new RemittanceAction(item.getBatch().getId(), item.getId(), "POSTING_FAILED", actor,
                    RemittancePostingStatus.PENDING.name(), RemittancePostingStatus.POSTING_FAILED.name(), e.getMessage(), item.getSourceType() + ":" + item.getSourceId(), reference));
        }
        return item;
    }

    /**
     * Crash-recovery sweep: a process dying after {@code RemittanceService.recordOutcome} commits
     * {@code postingStatus = PENDING} but before the controller's follow-up {@link #triggerPosting}
     * call ever runs is the only realistic way a confirmed-PAID item's posting stays stuck forever -
     * Postgres itself guarantees a crash mid-transaction can never leave a partially-committed state,
     * so sweeping every still-PENDING item and re-attempting its (idempotent) posting closes that
     * gap without operator intervention. Deliberately does NOT re-sweep POSTING_FAILED items - a
     * genuine downstream failure stays visible and requires an explicit operator retry (frontend
     * posting-retry action), never a silent, unbounded auto-retry loop against a broken external call.
     * Attributed to the batch's own authorizer (the real, already-accountable actor for this item),
     * not a synthetic "system" identity - this schema has no such row.
     */
    @Scheduled(fixedDelayString = "${hrms.remittance.posting-sweep-interval-ms:300000}", initialDelayString = "${hrms.remittance.posting-sweep-initial-delay-ms:120000}")
    public void sweepPendingPostings() {
        for (RemittanceItem pending : items.findByPostingStatus(RemittancePostingStatus.PENDING)) {
            if (pending.getStatus() != RemittanceItemStatus.PAID || pending.isUnderInvestigation()) {
                continue;
            }
            Employee actor = pending.getBatch().getAuthorizer() != null ? pending.getBatch().getAuthorizer() : pending.getBatch().getMaker();
            try {
                triggerPosting(pending.getId(), actor.getId());
            } catch (RuntimeException e) {
                log.warn("Remittance posting recovery sweep failed for item {}: {}", pending.getId(), e.getMessage());
            }
        }
    }

    private String finalizedBankReference(RemittanceItem item) {
        for (RemittanceItemAttempt a : attempts.findByItemIdOrderByAttemptNoDesc(item.getId())) {
            if (a.getFinalizedOutcomeId() != null) {
                return outcomes.findById(a.getFinalizedOutcomeId()).map(RemittanceItemAttemptOutcome::getBankReferenceConfirmed).orElse(null);
            }
        }
        return null;
    }

    private void postClaimSupplementaryBill(RemittanceItem item, String reference, Long actorId) {
        try {
            claimSupplementaryBillService.markPaid(item.getSourceId(), referenceOrFallback(reference, item), LocalDate.now(), actorId);
        } catch (BusinessRuleViolationException e) {
            if (!"CLAIM_SUPPLEMENTARY_ALREADY_PAID".equals(e.getMessage())) {
                throw e;
            } // already posted by an earlier, partially-failed attempt - idempotent success
        }
    }

    private void postLeaveSupplementaryDisbursement(RemittanceItem item, String reference, Long actorId) {
        try {
            supplementaryDisbursementService.markPaid(item.getSourceId(), referenceOrFallback(reference, item), LocalDate.now(), actorId);
        } catch (BusinessRuleViolationException e) {
            if (!"SUPPLEMENTARY_ALREADY_PAID".equals(e.getMessage())) {
                throw e;
            }
        }
    }

    /**
     * Marks this ONE beneficiary's own payment_status PAID (V274 - independent of the other
     * beneficiaries on the same settlement), then - only once EVERY beneficiary on the settlement is
     * PAID - calls {@code TerminalSettlementService.disburse()} exactly once to complete the
     * settlement-level lifecycle (status -&gt; DISBURSED). Without this, retiring {@code
     * TerminalSettlementController./disburse} would leave no path at all to that transition - see the
     * approved plan's correction on this. Uses a reference derived from the settlement id (not this
     * beneficiary's own bank reference) so two beneficiaries completing "at once" call disburse() with
     * the IDENTICAL reference, which disburse()'s own idempotency check treats as a safe no-op rather
     * than a conflict - the one place genuine concurrency across beneficiaries is expected.
     */
    private void postTerminalSettlementBeneficiary(RemittanceItem item, String reference, Employee actor) {
        TerminalSettlementBeneficiary ben = terminalSettlementBeneficiaries.findByIdForUpdate(item.getSourceId())
                .orElseThrow(() -> rule("TERMINAL_BENEFICIARY_NOT_FOUND"));
        if (!"PAID".equals(ben.getPaymentStatus())) {
            ben.markPaid(referenceOrFallback(reference, item), LocalDate.now());
        }
        Long settlementId = ben.getSettlement().getId();
        boolean allPaid = terminalSettlementBeneficiaries.findBySettlementId(settlementId).stream()
                .allMatch(b -> "PAID".equals(b.getPaymentStatus()));
        if (allPaid) {
            terminalSettlementService.disburse(settlementId, "REMIT-SETTLEMENT-" + settlementId, actor.getId());
        }
    }

    /**
     * Whole-batch, unconditional, and the only caller of {@code CpfLedgerSyncService.disburse()} -
     * never called until EVERY record in the frozen population (plan §10) has a finalized PAID
     * RemittanceItem, counted by distinct settled source record, never by attempt. If the gate isn't
     * met yet, this item has nothing further to post on its own and is marked POSTED trivially - the
     * real CPF posting fires once, from whichever item happens to be the last to reach this point.
     */
    private void postPayrollNet(RemittanceItem item, String reference, Employee actor) {
        PayrollMonthlyRecord record = payrollMonthlyRecords.findById(item.getSourceId()).orElseThrow(() -> rule("PAYROLL_RECORD_NOT_FOUND"));
        Long payrollBatchId = record.getBatch().getId();
        PayrollBatch batch = payrollBatches.lockForUpdate(payrollBatchId).orElseThrow(() -> rule("PAYROLL_BATCH_NOT_FOUND"));
        if (batch.getStatus() == PayrollBatchStatus.DISBURSED) {
            return; // already disbursed by a concurrent/earlier completion - idempotent
        }
        List<Long> populationTranIds = payrollBatchSnapshots.findSnapshotRecordTranIds(payrollBatchId);
        long paidCount = items.countPaidPayrollRecords(populationTranIds);
        if (paidCount < populationTranIds.size()) {
            return; // not every required employee payment is confirmed yet - nothing more to do here
        }
        cpfLedgerSyncService.disburse(payrollBatchId, actor.getId(), reference, "Payments & Remittance Workspace");
    }

    private String referenceOrFallback(String reference, RemittanceItem item) {
        return reference != null && !reference.isBlank() ? reference : "REMIT-ITEM-" + item.getId();
    }

    private Employee actor(Long id) {
        if (id == null) {
            throw rule("ACTOR_EMPLOYEE_REQUIRED");
        }
        return employees.findById(id).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));
    }

    private BusinessRuleViolationException rule(String code) {
        return new BusinessRuleViolationException(code);
    }
}
