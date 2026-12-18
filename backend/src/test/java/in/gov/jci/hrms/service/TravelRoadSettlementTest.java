package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaRoadResolution;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class TravelRoadSettlementTest {
    private TravelClaimJourneyLeg leg(String type, String fare, boolean actual) {
        var leg = new TravelClaimJourneyLeg(); leg.setSequenceNo(1); leg.setJourneyMode("ROAD"); leg.setRoadVehicleType(type);
        leg.setDistanceKm(new BigDecimal("15")); leg.setFareAmount(fare == null ? null : new BigDecimal(fare));
        leg.setActualFareClaim(actual); leg.setSelfVehicleMileageClaim("CAR".equals(type)); return leg;
    }
    private TadaRoadResolution rate(String max) {
        return TadaRoadResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 4, 1), null,
                1L, 3L, "E3", "TAXI", "ACTUAL_UP_TO_RATE_CEILING", new BigDecimal("16"),
                max == null ? null : new BigDecimal(max), null, LocalDate.of(2026, 11, 27));
    }
    @Test void ownCarUsesFullTaxiMileageWithoutBill() {
        var result = TravelRoadSettlement.calculate(leg("CAR", null, false), rate(null), false);
        assertThat(result.eligibleAmount()).isEqualByComparingTo("240");
        assertThat(result.fareBasis()).isEqualTo("RATE_CEILING");
    }
    @Test void taxiReceivesLowerRecordedFareOrCeilingWhenAbsent() {
        assertThat(TravelRoadSettlement.calculate(leg("TAXI", "100", false), rate(null), false).eligibleAmount()).isEqualByComparingTo("100");
        assertThat(TravelRoadSettlement.calculate(leg("TAXI", null, false), rate(null), false).eligibleAmount()).isEqualByComparingTo("240");
    }
    @Test void uploadedBillAndActualRequestDoNotAutomaticallyIncreaseEligibility() {
        var result = TravelRoadSettlement.calculate(leg("AUTO", "400", true), rate(null), true);
        assertThat(result.eligibleAmount()).isEqualByComparingTo("240");
        assertThat(result.claimedActualAmount()).isEqualByComparingTo("400");
        assertThat(result.reason()).contains("explicitly approved");
    }
    @Test void respectsConfiguredMaximumAndRequiresPositiveMileageInputs() {
        assertThat(TravelRoadSettlement.calculate(leg("CAR", null, false), rate("200"), false).eligibleAmount()).isEqualByComparingTo("200");
        var invalid = leg("CAR", null, false); invalid.setDistanceKm(BigDecimal.ZERO);
        assertThat(TravelRoadSettlement.calculate(invalid, rate(null), false).state()).isEqualTo("UNRESOLVED");
    }
    @Test void attachedBillNeedsRecordedAmountAndLowerBillAmountIsPaid() {
        assertThat(TravelRoadSettlement.calculate(leg("AUTO", null, false), rate(null), true).state()).isEqualTo("UNRESOLVED");
        assertThat(TravelRoadSettlement.calculate(leg("AUTO", "100", false), rate(null), true).eligibleAmount()).isEqualByComparingTo("100");
        assertThat(TravelRoadSettlement.calculate(leg("TAXI", "0", false), rate(null), false).eligibleAmount()).isEqualByComparingTo("0");
        assertThat(TravelRoadSettlement.calculate(leg("CAR", "100", false), rate(null), false).eligibleAmount()).isEqualByComparingTo("240");
    }
    private TravelRoadSettlement.ActualOption option(boolean requested, boolean bill, String amount) {
        return new TravelRoadSettlement.ActualOption(7L, 1, "TAXI", new BigDecimal("240"),
                new BigDecimal(amount), requested, bill);
    }
    @Test void defaultFinanceSettlementCannotUseUnapprovedHigherActualFare() {
        assertThat(TravelRoadSettlement.authorizedNet(new BigDecimal("1000"), List.of(option(true, true, "400")), List.of())).isEqualByComparingTo("1000");
    }
    @Test void explicitApprovalDoesNotDeductLowerFareTwice() {
        assertThat(TravelRoadSettlement.authorizedNet(new BigDecimal("1000"), List.of(option(true, true, "400")), List.of(7L))).isEqualByComparingTo("1160");
        assertThat(TravelRoadSettlement.authorizedNet(new BigDecimal("1000"), List.of(option(true, true, "100")), List.of(7L))).isEqualByComparingTo("1000");
    }
    @Test void rejectsUnsupportedUnrequestedForeignAndDuplicateActualApprovals() {
        assertThatThrownBy(() -> TravelRoadSettlement.authorizedNet(BigDecimal.TEN, List.of(option(true, false, "400")), List.of(7L))).hasMessageContaining("supporting bill");
        assertThatThrownBy(() -> TravelRoadSettlement.authorizedNet(BigDecimal.TEN, List.of(option(false, true, "400")), List.of(7L))).hasMessageContaining("employee request");
        assertThatThrownBy(() -> TravelRoadSettlement.authorizedNet(BigDecimal.TEN, List.of(option(true, true, "400")), List.of(8L))).hasMessageContaining("does not belong");
        assertThatThrownBy(() -> TravelRoadSettlement.authorizedNet(BigDecimal.TEN, List.of(option(true, true, "400")), List.of(7L, 7L))).hasMessageContaining("unique");
    }
    @Test void billOrClaimModeChangeInvalidatesRoadCalculation() {
        var leg = leg("TAXI", "400", false);
        String original = TravelRoadSettlement.fingerprint(List.of(leg), l -> false);
        leg.setActualFareClaim(true);
        assertThat(TravelRoadSettlement.fingerprint(List.of(leg), l -> false)).isNotEqualTo(original);
        assertThat(TravelRoadSettlement.fingerprint(List.of(leg), l -> true)).isNotEqualTo(TravelRoadSettlement.fingerprint(List.of(leg), l -> false));
    }
}
