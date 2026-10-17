package in.gov.jci.hrms.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** Optional, administrator-selected access added to the mandatory USER/SELF onboarding baseline. */
public record InitialAccessRequest(List<@Valid AdditionalRole> additionalRoles) {
    public InitialAccessRequest {
        additionalRoles = additionalRoles == null ? List.of() : List.copyOf(additionalRoles);
    }

    public record AdditionalRole(@NotBlank String roleCode, @NotBlank String scopeType) {
    }
}
