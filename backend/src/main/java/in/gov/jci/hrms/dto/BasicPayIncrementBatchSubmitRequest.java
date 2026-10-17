package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** POST /api/v1/basic-pay/increment-batches - submits the given (already-reviewed) employee ids for one increment month/year. */
public record BasicPayIncrementBatchSubmitRequest(
        @Min(1) @Max(12) int incrementMonth,
        int incrementYear,
        @NotEmpty List<Long> employeeIds
) {
}
