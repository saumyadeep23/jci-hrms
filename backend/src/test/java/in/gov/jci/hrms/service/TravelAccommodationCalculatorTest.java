package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaOutstationResolution;
import in.gov.jci.hrms.entity.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class TravelAccommodationCalculatorTest {
    private TravelClaimOvernightStay stay(int nights, String amount, boolean office) {
        var s = new TravelClaimOvernightStay();
        ReflectionTestUtils.setField(s, "id", 1L);
        s.setSequenceNo(1); s.setStayDate(LocalDate.of(2026, 11, 26));
        s.setCheckInDateTime(LocalDateTime.of(2026, 11, 26, 23, 30));
        s.setCheckOutDateTime(LocalDateTime.of(2026, 11, 26 + nights, 10, 0));
        s.setNumberOfNights(nights); s.setOfficeArranged(office); s.setAccommodationType("HOTEL");
        s.setClaimedAmount(amount == null ? null : new BigDecimal(amount));
        var destination = new TravelClaimTourLocation(); destination.setOtherDestination("Malda", "WB");
        s.setTourLocation(destination);
        return s;
    }
    private TadaOutstationResolution rate(LocalDate date) {
        return TadaOutstationResolution.resolved(1L, "JCI_TADA_2017", 1, LocalDate.of(2017, 4, 1), null,
                1L, 3L, "E3", "OTHERS", "CEILING", new BigDecimal("2000"), "FIXED", new BigDecimal("560"), null, date);
    }
    @Test void twoTourDatesProduceOneNightAndActualClaimBelowCeiling() {
        var result = TravelAccommodationCalculator.calculate(List.of(stay(1, "1500", false)), (city, date) -> rate(date), s -> true);
        assertThat(result.nights()).hasSize(1);
        var night = result.nights().getFirst();
        assertThat(night.date()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(night.ceilingAmount()).isEqualByComparingTo("2000");
        assertThat(night.eligibleAmount()).isEqualByComparingTo("1500");
    }
    @Test void officePaidHotelHasZeroReimbursementWithoutBill() {
        var result = TravelAccommodationCalculator.calculate(List.of(stay(1, null, true)), (city, date) -> rate(date), s -> false);
        assertThat(result.nights()).singleElement().satisfies(n -> {
            assertThat(n.state()).isEqualTo("OFFICE_ARRANGED");
            assertThat(n.eligibleAmount()).isEqualByComparingTo("0");
        });
        assertThat(result.incomplete()).isFalse();
    }
    @Test void missingBillCannotCreateReimbursementEvenWhenAmountIsEntered() {
        var result = TravelAccommodationCalculator.calculate(List.of(stay(1, "1800", false)), (city, date) -> rate(date), s -> false);
        assertThat(result.nights().getFirst().state()).isEqualTo("BILL_REQUIRED");
        assertThat(result.nights().getFirst().eligibleAmount()).isEqualByComparingTo("0");
        assertThat(result.incomplete()).isTrue();
    }
    @Test void aboveCeilingClaimIsCappedButOriginalAmountIsRetained() {
        var result = TravelAccommodationCalculator.calculate(List.of(stay(1, "2500", false)), (city, date) -> rate(date), s -> true);
        assertThat(result.nights().getFirst().claimedAmount()).isEqualByComparingTo("2500");
        assertThat(result.nights().getFirst().eligibleAmount()).isEqualByComparingTo("2000");
    }
    @Test void multipleNightsSplitBillExactlyAndExcludeCheckoutDate() {
        var result = TravelAccommodationCalculator.calculate(List.of(stay(3, "1000", false)), (city, date) -> rate(date), s -> true);
        assertThat(result.nights()).hasSize(3);
        assertThat(result.nights().stream().map(n -> n.eligibleAmount()).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1000");
        assertThat(result.nights()).noneMatch(n -> n.date().equals(LocalDate.of(2026, 11, 29)));
    }
    @Test void incorrectNightCountAndOverlapsRequireCorrection() {
        var mismatch = stay(1, "1000", false); mismatch.setNumberOfNights(2);
        assertThat(TravelAccommodationCalculator.calculate(List.of(mismatch), (city, date) -> rate(date), s -> true).incomplete()).isTrue();
        var result = TravelAccommodationCalculator.calculate(List.of(stay(1, "1000", false), stay(1, "1000", false)), (city, date) -> rate(date), s -> true);
        assertThat(result.incomplete()).isTrue();
        assertThat(result.nights()).allMatch(n -> n.eligibleAmount() == null);
    }
    @Test void missingRateOrClaimAmountCannotBecomeAutomaticCeilingPayment() {
        var noRate = TravelAccommodationCalculator.calculate(List.of(stay(1, "1000", false)), (city, date) -> null, s -> true);
        assertThat(noRate.policyGap()).isTrue(); assertThat(noRate.nights().getFirst().eligibleAmount()).isNull();
        var noAmount = TravelAccommodationCalculator.calculate(List.of(stay(1, null, false)), (city, date) -> rate(date), s -> true);
        assertThat(noAmount.nights().getFirst().eligibleAmount()).isEqualByComparingTo("0");
        assertThat(noAmount.incomplete()).isTrue();
    }
    @Test void changedBillOrOfficePaymentInvalidatesCalculationFingerprint() {
        var s = stay(1, "1000", false);
        String original = TravelAccommodationCalculator.fingerprint(List.of(s), v -> false);
        assertThat(TravelAccommodationCalculator.fingerprint(List.of(s), v -> true)).isNotEqualTo(original);
        s.setOfficeArranged(true);
        assertThat(TravelAccommodationCalculator.fingerprint(List.of(s), v -> false)).isNotEqualTo(original);
    }
}
