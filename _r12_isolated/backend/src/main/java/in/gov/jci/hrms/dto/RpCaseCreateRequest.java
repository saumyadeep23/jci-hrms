package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.RpCaseType;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.UUID;
public record RpCaseCreateRequest(@NotBlank String caseNumber, @NotBlank String cadreCode,
                                  @Min(2000) int vacancyYear, @NotNull LocalDate cutOffDate,
                                  @NotNull UUID seniorityVersionId, @NotNull RpCaseType caseType) { }
