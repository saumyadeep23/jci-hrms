package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import in.gov.jci.hrms.entity.EncashmentPaymentRoute;
import java.math.BigDecimal;

/** Body for both the HR (Gate 1) and Finance (Gate 2) approval endpoints - approve=false records a rejection with remarks. */
public record EncashmentGateDecisionRequest(
        @NotNull Boolean approve,
        @Size(max = 1000) String remarks,
        BigDecimal sanctionedGrossAmount,
        BigDecimal tdsAmount,
        EncashmentPaymentRoute paymentRoute,
        Integer payrollYear,
        Integer payrollMonth
) {
    /** HR gate and legacy callers do not provide finance-only sanction fields. */
    public EncashmentGateDecisionRequest(Boolean approve, String remarks) {
        this(approve, remarks, null, null, null, null, null);
    }
}
