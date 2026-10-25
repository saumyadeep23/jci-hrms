package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.SalaryTdsEntry;

import java.math.BigDecimal;
import java.time.Instant;

public record SalaryTdsEntryResponse(
        Long id,
        Long payrollBatchId,
        int batchRunVersion,
        Long employeeId,
        String employeeCode,
        String employeeName,
        String financialYear,
        int payrollMonth,
        int payrollYear,
        String regime,
        boolean defaultRegime,
        BigDecimal calculatedTds,
        BigDecimal finalTds,
        String adjustmentReason,
        BigDecimal cumulativeGrossYtd,
        BigDecimal cumulativeTdsYtd,
        String status,
        String preparedByName,
        Instant preparedAt,
        String approvedByName,
        Instant approvedAt) {

    public static SalaryTdsEntryResponse from(SalaryTdsEntry entry) {
        return new SalaryTdsEntryResponse(
                entry.getId(), entry.getPayrollBatch().getId(), entry.getBatchRunVersion(),
                entry.getEmployee().getId(), entry.getEmployee().getEmployeeCode(), entry.getEmployee().getFullName(),
                entry.getFinancialYear(), entry.getPayrollMonth(), entry.getPayrollYear(),
                entry.getRegime().name(), entry.isDefaultRegime(), entry.getCalculatedTds(), entry.getFinalTds(),
                entry.getAdjustmentReason(), entry.getCumulativeGrossYtd(), entry.getCumulativeTdsYtd(),
                entry.getStatus().name(), entry.getPreparedBy() != null ? entry.getPreparedBy().getFullName() : null, entry.getPreparedAt(),
                entry.getApprovedBy() != null ? entry.getApprovedBy().getFullName() : null, entry.getApprovedAt());
    }
}
