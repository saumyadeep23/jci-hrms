package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TravelClaimDaClaimLine;

import java.math.BigDecimal;
import java.time.LocalDate;

public record TravelClaimDaClaimLineResponse(
        Long id,
        Long claimId,
        LocalDate tourDate,
        BigDecimal claimedAmount,
        Long calculationSnapshotId
) {
    public static TravelClaimDaClaimLineResponse from(TravelClaimDaClaimLine line) {
        return new TravelClaimDaClaimLineResponse(
                line.getId(), line.getClaim().getId(), line.getTourDate(), line.getClaimedAmount(),
                line.getCalculationSnapshotId());
    }
}
