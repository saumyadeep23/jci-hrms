package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** POST /api/v1/basic-pay/increment-batches/{id}/generate-order. */
public record BasicPayGenerateOrderRequest(
        @NotNull @Size(min = 1, max = 100) String orderReference
) {
}
