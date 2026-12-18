package in.gov.jci.hrms.dto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.List;

public record TourForm(
    @NotBlank @Pattern(regexp="LOCAL|OUTSTATION") String tourType,
    @NotBlank @Pattern(regexp="FIRST_HALF|SECOND_HALF|FULL_DAY|MULTIPLE_DAYS") String duration,
    @NotNull LocalDate startDate, @NotNull LocalDate endDate,
    @NotBlank @Pattern(regexp="FIRST_HALF|SECOND_HALF") String startSession,
    @NotBlank @Pattern(regexp="FIRST_HALF|SECOND_HALF") String endSession,
    @NotBlank @Size(max=150) String origin, @NotBlank @Size(max=150) String destination,
    @NotBlank @Size(max=4000) String purpose,
    @Size(max=2000) String delayedReason, @Size(max=2000) String remarks,
    boolean officeVehicleRequired,
    @NotNull @Size(min=1,max=30) List<@Valid Journey> journeys,
    @NotNull @Size(max=30) List<@Valid Vehicle> vehicles) {
    public record Journey(@NotBlank @Size(max=150) String origin, @NotBlank @Size(max=150) String destination,
        @NotNull LocalDate date, @NotBlank @Pattern(regexp="AIR|TRAIN|BUS|TAXI|OWN_CAR|OWN_TWO_WHEELER|OFFICE_VEHICLE|OTHER") String mode,
        @Size(max=300) String otherMode) {}
    public record Vehicle(@NotBlank @Pattern(regexp="AIRPORT_DROP|AIRPORT_PICKUP|STATION_DROP|STATION_PICKUP|LOCAL_DUTY|OUTSTATION_DUTY") String requirement,
        @NotNull LocalDateTime pickupAt, LocalDateTime returnAt,
        @NotBlank @Size(max=300) String pickup, @NotBlank @Size(max=300) String drop) {}
}
