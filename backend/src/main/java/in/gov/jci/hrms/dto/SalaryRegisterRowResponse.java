package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;

import java.math.BigDecimal;
import java.util.Map;

/** Payroll Workspace Salary Register tab's row shape - one employee's one month, across whichever batch produced it. selectedHeadAmount is populated only when the caller supplied a salaryHead filter. */
public record SalaryRegisterRowResponse(
        Long tranId,
        Long batchId,
        Long employeeId,
        String batchNo,
        String empCode,
        String employeeName,
        String regionalOfficeName,
        String placeOfPosting,
        String designation,
        String postHeld,
        int salMonth,
        int salYear,
        int totalDays,
        BigDecimal penaltyDays,
        String financialYear,
        String batchStatus,
        BigDecimal grossAmount,
        BigDecimal totalDeductions,
        BigDecimal netAmount,
        BigDecimal selectedHeadAmount,
        Map<String, BigDecimal> salaryHeadAmounts) {

    public static SalaryRegisterRowResponse from(PayrollBatch batch, PayrollMonthlyRecord record, Employee employee,
                                                  String placeOfPosting, String postHeld, BigDecimal selectedHeadAmount, Map<String, BigDecimal> salaryHeadAmounts) {
        String officeName = employee.getRegionalOffice() != null ? employee.getRegionalOffice().getName() : null;
        String designation = employee.getDesignation() != null ? employee.getDesignation().getTitle() : record.getDesgnCode();
        return new SalaryRegisterRowResponse(
                record.getTranId(), batch.getId(), employee.getId(), batch.getBatchNo(), record.getEmpCode(), employee.getFullName(), officeName,
                placeOfPosting, designation, postHeld, record.getMonth(), record.getYear(), record.getDaysInMonth(), record.getDaysLop(), batch.getFinancialYear(), batch.getStatus().name(),
                record.getGrossAmount(), record.getTotalDeductions(), record.getNetAmount(), selectedHeadAmount, salaryHeadAmounts);
    }
}
