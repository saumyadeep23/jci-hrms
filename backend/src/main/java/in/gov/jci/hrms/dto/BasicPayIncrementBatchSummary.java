package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.BasicPayBatchOperationStatus;

import java.time.Instant;

/** Batch Run History list row. */
public record BasicPayIncrementBatchSummary(
        Long batchId,
        String batchNumber,
        int incrementMonth,
        int incrementYear,
        Instant runAt,
        String runByEmployeeName,
        String runByDesignation,
        Integer effectedCount,
        Integer heldCount,
        String orderReference,
        BasicPayBatchOperationStatus status,
        BasicPayBatchOperationStatus serviceBookStatus,
        BasicPayBatchOperationStatus payrollBasicStatus,
        BasicPayBatchOperationStatus orderStatus
) {
}
