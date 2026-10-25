package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Summary returned by the batch create/list/calculate/finalize endpoints - PayrollBatch's own
 * aggregate roll-up totals, plus (Payroll Workspace) the HR/Finance/Disbursal lifecycle actor/
 * timestamp/remarks fields the Dashboard, HR Finalisation, and Finance Disbursal tabs need to show
 * who did what and when, rather than just the current status.
 */
public record PayrollBatchResponse(
        Long id,
        String batchNo,
        int salMonth,
        int salYear,
        String financialYear,
        String status,
        String batchType,
        LocalDate payDate,
        boolean historicalImport,
        int totalEmployees,
        BigDecimal totalGross,
        BigDecimal totalDeductions,
        BigDecimal totalNet,
        Long hrFinalizedByEmployeeId,
        String hrFinalizedByName,
        Instant hrFinalizedAt,
        String hrRemarks,
        Long financeApprovedByEmployeeId,
        String financeApprovedByName,
        Instant financeApprovedAt,
        String financeRemarks,
        String voucherRefNo,
        Long disbursedByEmployeeId,
        String disbursedByName,
        Instant disbursedAt,
        String paymentStatus) {

    public static PayrollBatchResponse from(PayrollBatch batch) {
        return new PayrollBatchResponse(batch.getId(), batch.getBatchNo(), batch.getSalMonth(), batch.getSalYear(),
                batch.getFinancialYear(), batch.getStatus().name(), batch.getBatchType().name(), batch.getPayDate(), batch.isHistoricalImport(),
                batch.getTotalEmployees(), batch.getTotalGross(), batch.getTotalDeductions(), batch.getTotalNet(),
                employeeId(batch.getHrFinalizedBy()), employeeName(batch.getHrFinalizedBy()), batch.getHrFinalizedAt(), batch.getHrRemarks(),
                employeeId(batch.getFinanceApprovedBy()), employeeName(batch.getFinanceApprovedBy()), batch.getFinanceApprovedAt(), batch.getFinanceRemarks(),
                batch.getVoucherRefNo(), employeeId(batch.getDisbursedBy()), employeeName(batch.getDisbursedBy()), batch.getDisbursedAt(),
                batch.getPaymentStatus().name());
    }

    private static Long employeeId(Employee employee) {
        return employee != null ? employee.getId() : null;
    }

    private static String employeeName(Employee employee) {
        return employee != null ? employee.getFullName() : null;
    }
}
