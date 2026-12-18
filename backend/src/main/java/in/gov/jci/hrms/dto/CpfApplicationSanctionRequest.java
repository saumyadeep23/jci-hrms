package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import jakarta.validation.constraints.PastOrPresent;

/** PUT /api/v1/payroll/trust/withdrawal-applications/{id}/sanction - CpfApplicationService.sanction(). tenureMonths only meaningful for a refundable rule (interestMethod configured); ignored otherwise. */
public record CpfApplicationSanctionRequest(
        @NotNull @Positive BigDecimal sanctionedAmount,
        Integer tenureMonths,
        BigDecimal basicPlusDa,
        BigDecimal propertyCost,
        BigDecimal payrollDeductionCapacity,
        BigDecimal outstandingLoan,
        @PastOrPresent LocalDate sanctionDate,
        Map<String, BigDecimal> headDebits
) {
    public CpfApplicationSanctionRequest(BigDecimal sanctionedAmount, Integer tenureMonths, BigDecimal basicPlusDa,
                                         BigDecimal propertyCost, BigDecimal payrollDeductionCapacity, BigDecimal outstandingLoan, LocalDate sanctionDate) {
        this(sanctionedAmount, tenureMonths, basicPlusDa, propertyCost, payrollDeductionCapacity, outstandingLoan, sanctionDate, null);
    }
    public CpfApplicationSanctionRequest(BigDecimal sanctionedAmount, Integer tenureMonths, BigDecimal basicPlusDa,
                                         BigDecimal propertyCost, BigDecimal payrollDeductionCapacity, BigDecimal outstandingLoan) {
        this(sanctionedAmount, tenureMonths, basicPlusDa, propertyCost, payrollDeductionCapacity, outstandingLoan, null, null);
    }
}
