package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

/** Creates a DRAFT reconciliation change request targeting one sanctioned seat. */
public record ReconciliationDraftDto(
        @NotNull Long targetPostId
) {}
