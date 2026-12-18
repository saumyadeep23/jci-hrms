package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.CpfLoanApplication;
import in.gov.jci.hrms.entity.CpfLoanApplicationStatus;
import in.gov.jci.hrms.entity.CpfLoanRecoveryPhase;
import in.gov.jci.hrms.entity.CpfLoanRecoveryStatus;
import in.gov.jci.hrms.entity.CpfLoanType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

public record CpfLoanApplicationResponse(
        Long id,
        String loanApplicationNo,
        Long employeeId,
        String employeeCode,
        String employeeName,
        /** Employee.cpfAcNo - the CPF Trust's own principal account identifier, nullable until onboarding assigns one (see CpfAcNoGeneratorService). */
        String employeeCpfAcNo,
        /** Employee.department.name - supporting context only (never the primary identifier) for the Loan & Recovery Desk's search/filter bar. */
        String employeeDepartmentName,
        CpfLoanType loanType,
        String purpose,
        String applicationReason,
        BigDecimal appliedAmount,
        BigDecimal sanctionedAmount,
        String sanctionOrderNo,
        LocalDate sanctionDate,
        BigDecimal sancNrwEe,
        BigDecimal sancNrwEr,
        BigDecimal sancNrwVpf,
        BigDecimal baseCpfRate,
        BigDecimal interestRate,
        BigDecimal totalInterestAmount,
        BigDecimal monthlyRecoveryPrincipal,
        BigDecimal monthlyRecoveryInterest,
        int totalInstallments,
        int recoveredInstallments,
        int totalInterestInstallments,
        int recoveredInterestInstallments,
        BigDecimal outstandingBalance,
        BigDecimal outstandingInterest,
        CpfLoanRecoveryPhase recoveryPhase,
        boolean isPreclosed,
        Instant preclosedAt,
        CpfLoanApplicationStatus status,
        String rejectionRemarks,
        Instant disbursedAt,
        Instant createdAt,
        /** Part 7/38 - the cpf_application.id this loan was bridged from, when it originated through the rule-engine refundable-withdrawal flow rather than being applied directly through this service. Null for a directly-applied loan. */
        java.util.UUID cpfApplicationId,
        /** See CpfLoanRecoveryStatus's own javadoc - derived at read time from disbursedAt/recovered installment counts, not stored. */
        CpfLoanRecoveryStatus recoveryStatus,
        /** The principal+interest amount expected this recovery cycle (whichever phase the loan is currently in) - 0 when recoveryStatus is NOT_APPLICABLE or RECOVERED. */
        BigDecimal currentCycleDue,
        java.time.YearMonth recoveryCommencementPeriod
) {
    public static CpfLoanApplicationResponse from(CpfLoanApplication loan) {
        return from(loan, null);
    }

    public static CpfLoanApplicationResponse from(CpfLoanApplication loan, CpfLoanRecoveryStatus reconciledStatus) {
        return new CpfLoanApplicationResponse(
                loan.getId(), loan.getLoanApplicationNo(), loan.getEmployee().getId(), loan.getEmployee().getEmployeeCode(),
                loan.getEmployee().getFullName(), loan.getEmployee().getCpfAcNo(), loan.getEmployee().getDepartment().getName(),
                loan.getLoanType(), loan.getPurpose(), loan.getApplicationReason(),
                loan.getAppliedAmount(), loan.getSanctionedAmount(), loan.getSanctionOrderNo(), loan.getSanctionDate(),
                loan.getSancNrwEe(), loan.getSancNrwEr(), loan.getSancNrwVpf(),
                loan.getBaseCpfRate(), loan.getInterestRate(), loan.getTotalInterestAmount(),
                loan.getMonthlyRecoveryPrincipal(), loan.getMonthlyRecoveryInterest(), loan.getTotalInstallments(),
                loan.getRecoveredInstallments(), loan.getTotalInterestInstallments(), loan.getRecoveredInterestInstallments(),
                loan.getOutstandingBalance(), loan.getOutstandingInterest(), loan.getRecoveryPhase(), loan.isPreclosed(), loan.getPreclosedAt(),
                loan.getStatus(), loan.getRejectionRemarks(), loan.getDisbursedAt(), loan.getCreatedAt(), loan.getCpfApplicationId(),
                reconciledStatus != null ? reconciledStatus : computeRecoveryStatus(loan), computeCurrentCycleDue(loan),
                loan.getEffectiveRecoveryStartDate() == null ? null : java.time.YearMonth.from(loan.getEffectiveRecoveryStartDate()));
    }

    private static CpfLoanRecoveryStatus computeRecoveryStatus(CpfLoanApplication loan) {
        if (loan.getStatus() != CpfLoanApplicationStatus.DISBURSED || loan.getDisbursedAt() == null) {
            return CpfLoanRecoveryStatus.NOT_APPLICABLE;
        }
        if (loan.isPreclosed() || loan.getRecoveryPhase() == CpfLoanRecoveryPhase.CLOSED) {
            return CpfLoanRecoveryStatus.RECOVERED;
        }
        int totalExpectedCycles = loan.getTotalInstallments() + loan.getTotalInterestInstallments();
        int recoveredCycles = loan.getRecoveredInstallments() + loan.getRecoveredInterestInstallments();
        java.time.YearMonth firstRecovery = java.time.YearMonth.from(loan.getEffectiveRecoveryStartDate());
        long elapsedCycles = ChronoUnit.MONTHS.between(firstRecovery, java.time.YearMonth.now()) + 1;
        long expectedByNow = Math.min(Math.max(elapsedCycles, 0), totalExpectedCycles);
        long gap = expectedByNow - recoveredCycles;
        if (gap <= 0) {
            return CpfLoanRecoveryStatus.CURRENT;
        }
        return gap == 1 ? CpfLoanRecoveryStatus.DUE_THIS_MONTH : CpfLoanRecoveryStatus.OVERDUE;
    }

    private static BigDecimal computeCurrentCycleDue(CpfLoanApplication loan) {
        if (loan.getStatus() != CpfLoanApplicationStatus.DISBURSED || loan.isPreclosed()) {
            return BigDecimal.ZERO;
        }
        if (loan.getEffectiveRecoveryStartDate() != null && java.time.YearMonth.now().isBefore(java.time.YearMonth.from(loan.getEffectiveRecoveryStartDate()))) return BigDecimal.ZERO;
        return switch (loan.getRecoveryPhase()) {
            case PRINCIPAL -> loan.getMonthlyRecoveryPrincipal();
            case INTEREST -> loan.getMonthlyRecoveryInterest();
            case CLOSED -> BigDecimal.ZERO;
        };
    }
}
