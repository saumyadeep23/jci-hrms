package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CpfSanctionPreviewResponse(
        LocalDate serverDate, LocalDate sanctionDate, boolean backlogDateEnabled,
        LocalDate balanceAsOf, List<HeadBalance> headBalances,
        CpfApplicationEligibilityResponse eligibility, RepaymentPreviewResponse repaymentPreview,
        List<PreviousWithdrawal> previousWithdrawals, boolean canSanction, String validationMessage,
        java.time.YearMonth recoveryCommencementPeriod) {
    public record HeadBalance(String headCode, String headName, BigDecimal availableBalance,
                              BigDecimal proposedDebit, BigDecimal balanceAfterDebit, boolean debitAllowed) {}
    public record PreviousWithdrawal(Long ledgerId, LocalDate date, String reference, String description,
                                     BigDecimal employeeDebit, BigDecimal vpfDebit, BigDecimal employerDebit,
                                     BigDecimal totalDebit) {}
}
