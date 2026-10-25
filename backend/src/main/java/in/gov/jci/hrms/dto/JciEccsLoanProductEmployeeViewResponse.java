package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.JciEccsLoanInterestRate;
import in.gov.jci.hrms.entity.JciEccsLoanProduct;

import java.math.BigDecimal;

/**
 * The narrow, non-administrative slice of {@code jcieccs_loan_product}/{@code jcieccs_loan_interest_rate}
 * an employee needs to self-serve eligibility/preview - active products only, current rate only. No
 * revision history, no inactive products, no admin maintenance fields (see JciEccsLoanMasterController's
 * own javadoc for why the full /products /rates endpoints stay JCIECCS_VIEW-gated).
 */
public record JciEccsLoanProductEmployeeViewResponse(
        String productCode,
        String productName,
        BigDecimal maxAmount,
        int maxTenureMonths,
        boolean topupAllowed,
        BigDecimal topupMinRepaidPct,
        BigDecimal annualInterestRate
) {
    public static JciEccsLoanProductEmployeeViewResponse from(JciEccsLoanProduct product, JciEccsLoanInterestRate currentRate) {
        return new JciEccsLoanProductEmployeeViewResponse(product.getProductCode().name(), product.getProductName(),
                product.getMaxAmount(), product.getMaxTenureMonths(), product.isTopupAllowed(), product.getTopupMinRepaidPct(),
                currentRate.getAnnualInterestRate());
    }
}
