package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;

/**
 * Request body for submitting a roster mapping (either from DRAFT or directly as a new submission).
 * All fields are required at submission; they may remain null while the request is in DRAFT.
 */
public record RosterMappingSubmitDto(
        @NotNull(message = "targetPostId is required")
        Long targetPostId,

        @NotBlank(message = "rosterCategory is required")
        @Pattern(regexp = "SC|ST|OBC|EWS|UR", message = "rosterCategory must be one of SC, ST, OBC, EWS, UR")
        String rosterCategory,

        @NotBlank(message = "rosterPointReference is required")
        String rosterPointReference,

        @NotBlank(message = "liaisonOfficerReference is required")
        String liaisonOfficerReference,

        Long liaisonOfficerEmployeeId,

        @NotNull(message = "verifiedOn is required")
        LocalDate verifiedOn,

        @NotNull(message = "effectiveFrom is required")
        LocalDate effectiveFrom,

        @NotBlank(message = "sourceOrderReference is required")
        String sourceOrderReference,

        @NotNull(message = "sourceOrderDate is required")
        LocalDate sourceOrderDate,

        String remarks
) {
}
