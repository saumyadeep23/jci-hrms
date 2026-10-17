package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class TravelClaimBillServiceTest {
    @Test void collapses_repeated_fixed_daily_rates() {
        assertThat(TravelClaimBillService.daBreakup("[{\"state\":\"RESOLVED\",\"daBasis\":\"FIXED\",\"ratePercent\":200,\"eligibleAmount\":1500},{\"state\":\"RESOLVED\",\"daBasis\":\"FIXED\",\"ratePercent\":200,\"eligibleAmount\":1500}]")).containsExactly("200% @ Rs. 750 = Rs. 3,000");
    }
    @Test void keeps_distinct_fixed_daily_rates() {
        assertThat(TravelClaimBillService.daBreakup("[{\"state\":\"RESOLVED\",\"daBasis\":\"FIXED\",\"ratePercent\":200,\"eligibleAmount\":1500},{\"state\":\"RESOLVED\",\"daBasis\":\"FIXED\",\"ratePercent\":150,\"eligibleAmount\":600}]")).containsExactly("200% @ Rs. 750 = Rs. 1,500", "150% @ Rs. 400 = Rs. 600");
    }
    @Test void labels_actual_up_to_ceiling_without_inventing_payable_amount() {
        assertThat(TravelClaimBillService.daBreakup("[{\"state\":\"RESOLVED\",\"daBasis\":\"ACTUAL_UP_TO_CEILING\",\"ratePercent\":200,\"ceilingAmount\":750}]")).containsExactly("Actual DA up to Rs. 750 (200%)");
    }
    @Test void fails_closed_for_unresolved_da() {
        assertThat(TravelClaimBillService.daBreakup("[{\"state\":\"POLICY_CONFIGURATION_GAP\",\"daBasis\":\"FIXED\"}]")).containsExactly("UNRESOLVED - see policy calculation");
    }
    @Test void requires_exact_total_reconciliation_for_2100_regression() {
        String detail="[{\"state\":\"RESOLVED\",\"daBasis\":\"FIXED\",\"ratePercent\":200,\"eligibleAmount\":1500},{\"state\":\"RESOLVED\",\"daBasis\":\"FIXED\",\"ratePercent\":150,\"eligibleAmount\":600}]";
        assertThat(TravelClaimBillService.daBreakup(detail,new java.math.BigDecimal("2100"))).containsExactly("200% @ Rs. 750 = Rs. 1,500", "150% @ Rs. 400 = Rs. 600");
    }
}
