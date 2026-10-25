package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.ReportActivityLog;

import java.time.Instant;

/** History & Audit tab's report-activity row. historicalImportBatch lets the UI keep historical imported batches visibly separate from live-workflow activity, same distinction PayrollBatchResponse.historicalImport already draws elsewhere in the workspace. */
public record ReportActivityLogResponse(
        Long id,
        String reportType,
        String financialYear,
        Integer payrollMonth,
        Integer payrollYear,
        Long batchId,
        String batchNo,
        boolean historicalImportBatch,
        Long regionalOfficeId,
        String regionalOfficeName,
        Long actorEmployeeId,
        String actorName,
        Instant generatedAt,
        String outcome,
        String outputReference,
        String failureDetail) {

    public static ReportActivityLogResponse from(ReportActivityLog log) {
        return new ReportActivityLogResponse(
                log.getId(),
                log.getReportType(),
                log.getFinancialYear(),
                log.getPayrollMonth(),
                log.getPayrollYear(),
                log.getBatch() != null ? log.getBatch().getId() : null,
                log.getBatch() != null ? log.getBatch().getBatchNo() : null,
                log.getBatch() != null && log.getBatch().isHistoricalImport(),
                log.getRegionalOffice() != null ? log.getRegionalOffice().getId() : null,
                log.getRegionalOffice() != null ? log.getRegionalOffice().getName() : null,
                log.getActorEmployee() != null ? log.getActorEmployee().getId() : null,
                log.getActorEmployee() != null ? log.getActorEmployee().getFullName() : null,
                log.getGeneratedAt(),
                log.getOutcome().name(),
                log.getOutputReference(),
                log.getFailureDetail());
    }
}
