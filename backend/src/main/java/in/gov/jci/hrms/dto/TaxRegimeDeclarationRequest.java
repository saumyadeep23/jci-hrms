package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TaxRegimeType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record TaxRegimeDeclarationRequest(
        @NotNull TaxRegimeType selectedRegime,
        @Size(max = 255) String remarks
) {
}
