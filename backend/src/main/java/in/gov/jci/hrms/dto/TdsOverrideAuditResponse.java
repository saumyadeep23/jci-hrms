package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PayrollTaxOverrideAudit;

import java.math.BigDecimal;
import java.time.Instant;

/** Payroll Workspace TDS tab's immutable audit-history row (V245) - one CREATE/REPLACE/CANCEL action. */
public record TdsOverrideAuditResponse(
        Long id,
        Long employeeId,
        String financialYear,
        int payrollMonth,
        int payrollYear,
        String actionType,
        BigDecimal oldAmount,
        BigDecimal newAmount,
        String reason,
        String actor,
        Instant createdAt) {

    public static TdsOverrideAuditResponse from(PayrollTaxOverrideAudit audit) {
        return new TdsOverrideAuditResponse(audit.getId(), audit.getEmployee().getId(), audit.getFinancialYear(),
                audit.getPayrollMonth(), audit.getPayrollYear(), audit.getActionType().name(),
                audit.getOldAmount(), audit.getNewAmount(), audit.getReason(), audit.getActor(), audit.getCreatedAt());
    }
}
