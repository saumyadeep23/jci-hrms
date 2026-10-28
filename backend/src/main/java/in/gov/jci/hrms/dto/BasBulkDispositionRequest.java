package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotBlank;
import java.util.List;

/** Explicit bulk decision for selected, still-undecided INCOMPLETE BAS rows. */
public record BasBulkDispositionRequest(@NotEmpty List<Long> rowIds, @NotBlank String disposition, String reason) { }
