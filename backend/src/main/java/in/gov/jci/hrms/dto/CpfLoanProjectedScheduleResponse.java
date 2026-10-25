package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * A forward projection of a DISBURSED CPF loan's REMAINING installments, built from the loan's own
 * live outstandingBalance/outstandingInterest/recoveryPhase and its sanctioned monthlyRecoveryPrincipal/
 * monthlyRecoveryInterest - the exact {@code min(standardInstallment, outstanding)} rule
 * CpfLedgerSyncService.applyTwoPhaseLoanRecovery already applies when payroll recovery actually posts,
 * never a generic reducing-balance EMI recomputation (CPF loans are not amortized that way: principal is
 * recovered in full first via fixed installments, then interest, never both at once - see
 * CpfLoanRecoveryPhase's own javadoc). Every row is PROJECTED, not posted - see
 * CpfLoanRecoveryHistoryEntryResponse for the actual posted recovery feed.
 */
public record CpfLoanProjectedScheduleResponse(
        boolean available,
        String unavailableReason,
        String assumptionNote,
        List<CpfLoanProjectedInstallmentRow> installments
) {
    public static CpfLoanProjectedScheduleResponse unavailable(String reason) {
        return new CpfLoanProjectedScheduleResponse(false, reason, null, List.of());
    }

    public record CpfLoanProjectedInstallmentRow(
            int installmentNo,
            /** "PRINCIPAL" or "INTEREST" - CPF never recovers both in the same cycle (see this response's own javadoc). */
            String phase,
            BigDecimal amount,
            BigDecimal balanceAfter
    ) {
    }
}
