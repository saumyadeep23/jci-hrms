package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

/** confirmation must equal the literal "ROLLBACK BAS APPLY", the same typed-confirmation pattern the old prepare-reimport action used. */
public record BasBatchRollbackRequest(@NotBlank String reason, @NotBlank String confirmation) { }
