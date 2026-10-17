package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Read-only, movement-preserving projection before an EL baseline is applied. */
public record UnifiedElReconciliationPreview(UUID baselineId, Long employeeId, String employeeCode,
    BigDecimal verifiedTotalOpeningEl, BigDecimal mainElCredit, BigDecimal separateElCredit,
    BigDecimal currentMovement, BigDecimal reservedMovement, BigDecimal encashedMovement,
    BigDecimal resultingCurrentEl, BigDecimal resultingAvailableEl, BigDecimal resultingSeparateEl,
    boolean alreadyApplied) {}
