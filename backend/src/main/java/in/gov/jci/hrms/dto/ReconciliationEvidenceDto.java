package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;

/** Adds an evidence / document reference to a reconciliation request. */
public record ReconciliationEvidenceDto(
        @NotBlank
        @Pattern(regexp = "SOURCE_DOC|CLEARANCE_ORDER|EVIDENCE",
                 message = "refType must be SOURCE_DOC, CLEARANCE_ORDER, or EVIDENCE")
        String refType,
        @NotBlank String refText,
        LocalDate refDate,
        String notes
) {}
