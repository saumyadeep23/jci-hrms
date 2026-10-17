package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** Direct reconciliation assignment: link a legacy/unmapped post to a sanctioned scale group. */
public record PostGroupAssignmentRequest(
        @NotNull Long postId,
        @NotNull Long groupId,
        @NotNull LocalDate effectiveDate
) {}
