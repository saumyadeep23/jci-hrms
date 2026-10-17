package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

public record BasReimportPreparationRequest(@NotNull LocalDate fromDate, @NotNull LocalDate toDate, @NotNull String confirmation) { }
