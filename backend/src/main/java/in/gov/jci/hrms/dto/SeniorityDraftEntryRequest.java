package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;

public record SeniorityDraftEntryRequest(
    @NotNull Long employeeId,
    @Positive int seniorityRank,
    @NotBlank String appointmentType,
    @NotNull LocalDate regularAppointmentDate,
    String selectionOrderReference,
    String selectListReference,
    Integer feederSeniorityRank,
    String remarks
) {}
