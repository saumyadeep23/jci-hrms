package in.gov.jci.hrms.dto;

import java.time.LocalDate;

/**
 * Employee portal: declare one currently-detected above-ceiling exceedance (TA3). The identified
 * item (by componentType + legId/stayId/tourDate) must match a real, current exceedance against the
 * claim's latest calculation snapshot - {@code TravelClaimAboveCeilingService} recomputes and
 * verifies it independently; the claimed/ceiling amounts are never taken from the request body.
 */
public record TravelClaimAboveCeilingDeclarationRequest(
        String componentType,
        Long legId,
        Long stayId,
        LocalDate tourDate,
        String reason,
        Long supportingDocumentId
) {}
