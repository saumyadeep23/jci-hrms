package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.*;
import java.time.*;
public record CombinedLeavePeriodRequest(@NotNull LocalDate startDate,@NotNull LocalDate endDate,
        @NotNull Long rhHolidayId,@NotBlank String reason,Boolean outstationIntent,Instant outstationDepartureAt,
        Instant outstationReturnAt,String outstationAddress,String outstationContact) {}
