package in.gov.jci.hrms.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** ESS submission body for POST /api/v1/ess/family-nominees/change-requests - the same whole-register payload shape the existing HR "Save Changes" action uses. */
public record FamilyNomineeChangeRequestCreateRequest(
        @NotNull @Valid EmployeeFamilyNomineeCompositeRequest payload,
        @NotBlank String reason
) {
}
