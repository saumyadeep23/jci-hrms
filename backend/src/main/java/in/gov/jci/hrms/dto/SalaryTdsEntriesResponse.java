package in.gov.jci.hrms.dto;

import java.util.List;

public record SalaryTdsEntriesResponse(Long payrollBatchId, int batchRunVersion, String batchStatus, List<SalaryTdsBatchEntryRow> rows) {
}
