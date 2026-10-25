package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/** A reconciled payroll financial view for one period or the financial year to date. */
public record PayrollDashboardAmountsResponse(
        BigDecimal salary,
        BigDecimal allowances,
        BigDecimal cea,
        BigDecimal encashment,
        BigDecimal gross,
        BigDecimal tds,
        BigDecimal professionalTax,
        BigDecimal groupInsurance,
        BigDecimal totalDeductions,
        BigDecimal netPayment,
        BigDecimal employerCpf,
        BigDecimal pension,
        BigDecimal employerNps) {
}
