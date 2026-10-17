package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One currently-detected "claimed amount exceeds the resolved applicable ceiling" item against the
 * latest TA2 calculation snapshot (TA3), before any declaration has been recorded for it.
 * {@code declared} is true when a {@link TravelClaimAboveCeilingDeclarationResponse} already covers
 * this exact item for this exact snapshot version.
 */
public record TravelClaimAboveCeilingExceedance(
        Long calculationSnapshotId,
        Integer calculationSnapshotVersion,
        String componentType,
        Long legId,
        Integer legSequenceNo,
        Long stayId,
        Integer staySequenceNo,
        Long daClaimLineId,
        LocalDate tourDate,
        BigDecimal claimedAmount,
        BigDecimal ceilingAmount,
        boolean declared
) {}
