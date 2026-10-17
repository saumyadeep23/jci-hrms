package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One calendar day's resolved DA calculation (TA2, output #5 per day). {@code tourNature} is
 * carried over from the day splitter; LOCAL_TOUR days never reach a duration-slab lookup (they use
 * {@link TravelClaimLocalTourDayCalculation}'s flat daily rate instead), so {@code state}/
 * {@code ratePercent} are only meaningful for OUTSTATION days.
 *
 * <p>{@code ceilingAmount} (TA3 addition) is only populated for {@code daBasis = ACTUAL_UP_TO_CEILING}
 * (the resolved policy's daily DA ceiling, i.e. {@code TadaOutstationResolution.daAmount()} - previously
 * only surfaced inside the free-text {@code reason}); for {@code daBasis = FIXED}, {@code eligibleAmount}
 * is itself the exact, fully-determined admissible amount, so there is no separate ceiling.
 */
public record TravelClaimDayWiseDaCalculation(
        LocalDate date,
        long minutesAway,
        String tourNature,
        String cityCategory,
        boolean incompleteInput,
        String incompleteReason,
        String state,
        String reason,
        Long policyRowId,
        String daBasis,
        BigDecimal ratePercent,
        BigDecimal eligibleAmount,
        boolean amountDeferredToTa3,
        BigDecimal ceilingAmount
) {}
