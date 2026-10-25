package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.service.JciEccsAmortizationService.JciEccsLoanInstallmentPreview;

import java.math.BigDecimal;

public record JciEccsLoanInstallmentPreviewResponse(
        int installmentNo,
        BigDecimal openingPrincipal,
        int principalDue,
        BigDecimal interestDue,
        BigDecimal closingPrincipal
) {
    public static JciEccsLoanInstallmentPreviewResponse from(JciEccsLoanInstallmentPreview row) {
        return new JciEccsLoanInstallmentPreviewResponse(row.installmentNo(), row.openingPrincipal(), row.principalDue(),
                row.interestDue(), row.closingPrincipal());
    }
}
