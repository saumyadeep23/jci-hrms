package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostMovementType;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public record MovementSubmitDto(
        @NotNull PostMovementType movementType,
        @NotNull Long employeeId,
        Long sourcePostId,
        Long destinationPostId,
        @NotNull LocalDate effectiveDate,
        @NotNull String orderReference,
        @NotNull LocalDate orderDate,
        String reason,
        String remarks
) {
}
