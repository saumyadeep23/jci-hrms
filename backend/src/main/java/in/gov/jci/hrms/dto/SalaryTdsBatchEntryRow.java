package in.gov.jci.hrms.dto;

/** One row per employee actually produced by the batch's current run - entry is null when a Maker hasn't acted on this employee yet. */
public record SalaryTdsBatchEntryRow(Long employeeId, String employeeCode, String employeeName, SalaryTdsEntryResponse entry) {
}
