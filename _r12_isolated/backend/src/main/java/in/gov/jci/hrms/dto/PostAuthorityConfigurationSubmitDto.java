package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDate;

/**
 * Request body for submitting a POST-08 authority configuration/deassignment request (from DRAFT
 * or RETURNED). Which fields are required depends on the request's fixed authorityType/requestType
 * (set at draft creation) - enforced in PostAuthorityConfigurationService, mirroring how POST-06/07
 * validate their own submit DTOs beyond bean validation.
 *
 * <p>CREATE: departmentId/regionalOfficeId/dpcId - only the one matching authorityType is used;
 * hodPrecedence only for HOD; effectiveFrom is the new configuration's start date.
 * <p>DEASSIGN: effectiveTo is the end date applied to the target configuration; the scope fields
 * are ignored (the scope is inherited from the target configuration).
 */
public record PostAuthorityConfigurationSubmitDto(
        Long departmentId,
        Long regionalOfficeId,
        Long dpcId,
        Integer hodPrecedence,

        LocalDate effectiveFrom,
        LocalDate effectiveTo,

        @NotBlank(message = "sourceReference is required")
        String sourceReference,

        String remarks
) {
}
