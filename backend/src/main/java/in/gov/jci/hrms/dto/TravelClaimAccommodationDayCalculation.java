package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One occupied night: policy ceiling, allocated claim, and provisional reimbursement are separate.
 * Historical snapshots may have null stay/evidence/reimbursement fields and remain read-only.
 */
public record TravelClaimAccommodationDayCalculation(
        LocalDate date,
        String cityCategory,
        String state,
        String reason,
        Long policyRowId,
        String roomRentBasis,
        BigDecimal ceilingAmount,
        boolean amountDeferredToTa3,
        Long stayId,
        BigDecimal claimedAmount,
        BigDecimal eligibleAmount,
        Boolean officeArranged,
        Boolean billProvided
) {
    public TravelClaimAccommodationDayCalculation(LocalDate date, String cityCategory, String state, String reason,
            Long policyRowId, String roomRentBasis, BigDecimal ceilingAmount, boolean amountDeferredToTa3) {
        this(date, cityCategory, state, reason, policyRowId, roomRentBasis, ceilingAmount, amountDeferredToTa3,
                null, null, null, null, null);
    }
}
