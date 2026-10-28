package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.time.LocalTime;
import java.util.List;

/** Applies common time-of-day values to each selected row's own BAS attendance date. */
public record BasBulkCorrectionRequest(@NotEmpty List<Long> rowIds, LocalTime correctedInTime, LocalTime correctedOutTime, @NotBlank String reason) { }
