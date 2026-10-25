package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Side-effect-free preview for the "Check Eligibility &amp; Apply" tab - every figure here is computed by
 * the same {@code JciEccsAmortizationService}/product-master data the real createLoan/restructure/topUp
 * services use (see JciEccsLoanRequestService's own javadoc), never persisted and never a submission.
 * When {@code eligible} is false, {@code ineligibilityReason} carries the exact reason the real submit
 * call would also reject with - the preview never silently hides an ineligible scenario behind numbers.
 */
public record JciEccsLoanPreviewResponse(
        boolean eligible,
        String ineligibilityReason,
        BigDecimal principal,
        int tenureMonths,
        BigDecimal annualInterestRate,
        int standardInstallment,
        BigDecimal firstInstallmentInterest,
        BigDecimal totalInterest,
        BigDecimal totalRecovery,
        /** Existing outstanding principal being carried forward (RESTRUCTURE/TOPUP only; null for NEW_LOAN). */
        BigDecimal existingOutstanding,
        List<JciEccsLoanInstallmentPreviewResponse> installments
) {
    public static JciEccsLoanPreviewResponse ineligible(String reason) {
        return new JciEccsLoanPreviewResponse(false, reason, null, 0, null, 0, null, null, null, null, List.of());
    }
}
