package in.gov.jci.hrms.dto;

/** Payroll Workspace Salary Register tab's filter set - all fields optional (null = no filter on that dimension). */
public record SalaryRegisterFilter(
        String financialYear,
        Integer calendarYear,
        Integer month,
        Long regionalOfficeId,
        Long employeeId,
        String batchStatus,
        Integer salaryHead) {
}
