package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.CpfLoanBatchRecovery;
import in.gov.jci.hrms.entity.CpfLoanRecoveryPhase;
import in.gov.jci.hrms.entity.CpfLoanSettlementTransaction;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One row of a CPF loan's actual recovery history - merges {@link CpfLoanBatchRecovery} (payroll Head
 * 30/31 deductions actually posted by CpfLedgerSyncService) and {@link CpfLoanSettlementTransaction}
 * (direct out-of-payroll cash/instrument settlements) into a single chronological feed, since both are
 * genuine postings against the same loan's outstanding balance. There is no separate
 * adjustment/reversal record type in this system yet - EXCESS_LOAN_ALREADY_CLOSED/EXCESS_NO_OUTSTANDING
 * (see CpfLoanBatchRecoveryOutcome) are the closest thing to a "could not apply" record, surfaced here via
 * the status field rather than invented as a fabricated reversal row.
 */
public record CpfLoanRecoveryHistoryEntryResponse(
        Long id,
        /** "PAYROLL_DEDUCTION" or "CASH_SETTLEMENT". */
        String source,
        /** Payroll batch number, or the settlement receipt voucher number. */
        String referenceNo,
        /** e.g. "Principal Recovery (Head 30)", "Interest Recovery (Head 31)", "Cash Settlement (CASH)". */
        String actionType,
        BigDecimal amount,
        /** The batch-recovery outcome name, or "COMPLETED" for a settlement (settlements have no partial/failure state). */
        String status,
        Instant postingDate
) {
    public static CpfLoanRecoveryHistoryEntryResponse fromBatchRecovery(CpfLoanBatchRecovery recovery) {
        String phaseLabel = recovery.getRecoveryPhase() == CpfLoanRecoveryPhase.INTEREST
                ? "Interest Recovery (Head 31)"
                : "Principal Recovery (Head 30)";
        return new CpfLoanRecoveryHistoryEntryResponse(
                recovery.getId(), "PAYROLL_DEDUCTION", recovery.getPayrollBatch().getBatchNo(), phaseLabel,
                recovery.getAmountRecovered(), recovery.getOutcome().name(), recovery.getCreatedAt());
    }

    public static CpfLoanRecoveryHistoryEntryResponse fromSettlement(CpfLoanSettlementTransaction settlement) {
        return new CpfLoanRecoveryHistoryEntryResponse(
                settlement.getId(), "CASH_SETTLEMENT", settlement.getReceiptVoucherNo(),
                "Cash Settlement (" + settlement.getSettlementType() + ")",
                settlement.getTotalAmountPaid(), "COMPLETED", settlement.getCreatedAt());
    }
}
