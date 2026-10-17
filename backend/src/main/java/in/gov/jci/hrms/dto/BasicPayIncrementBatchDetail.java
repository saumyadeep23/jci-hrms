package in.gov.jci.hrms.dto;

import java.util.List;

/** Batch Run History drill-down: the batch's own summary row plus its employee-wise items. */
public record BasicPayIncrementBatchDetail(
        BasicPayIncrementBatchSummary batch,
        List<BasicPayIncrementBatchItemDetail> items
) {
}
