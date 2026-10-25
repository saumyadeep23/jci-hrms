package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * The preparer's explicit decision for an INCOMPLETE bas_staged_rows entry that is not getting a
 * manual correction: PENDING_CLASSIFICATION (defer to the existing blank-day classification queue)
 * or EXCLUDED (drop this row from the batch - reason mandatory). A row left undecided blocks
 * submission; see BasLogImportService.submit().
 */
public record BasRowDispositionRequest(
        @NotBlank String disposition,
        String reason
) { }
