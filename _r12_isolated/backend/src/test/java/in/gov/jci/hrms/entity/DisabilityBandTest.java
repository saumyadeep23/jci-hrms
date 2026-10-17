package in.gov.jci.hrms.entity;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The two-value band, its label, and the non-destructive legacy derivation from a certified percentage. */
class DisabilityBandTest {

    @Test
    void labelsAreTheApprovedDropdownText() {
        assertThat(DisabilityBand.BELOW_40.getLabel()).isEqualTo("Below 40%");
        assertThat(DisabilityBand.AT_LEAST_40.getLabel()).isEqualTo("40% and above");
        assertThat(DisabilityBand.values()).containsExactly(DisabilityBand.BELOW_40, DisabilityBand.AT_LEAST_40);
    }

    @Test
    void doubleTaEligibility_isBelow40NotEligible_atLeast40Eligible() {
        assertThat(DisabilityBand.BELOW_40.isDoubleTaEligible()).isFalse();
        assertThat(DisabilityBand.AT_LEAST_40.isDoubleTaEligible()).isTrue();
    }

    @Test
    void legacyDerivation_0_1_39AreBelow40_40_100AreAtLeast40() {
        assertThat(DisabilityBand.fromPercentage(new BigDecimal("0"))).isEqualTo(DisabilityBand.BELOW_40);
        assertThat(DisabilityBand.fromPercentage(new BigDecimal("1"))).isEqualTo(DisabilityBand.BELOW_40);
        assertThat(DisabilityBand.fromPercentage(new BigDecimal("39"))).isEqualTo(DisabilityBand.BELOW_40);
        assertThat(DisabilityBand.fromPercentage(new BigDecimal("39.99"))).isEqualTo(DisabilityBand.BELOW_40);
        assertThat(DisabilityBand.fromPercentage(new BigDecimal("40"))).isEqualTo(DisabilityBand.AT_LEAST_40);
        assertThat(DisabilityBand.fromPercentage(new BigDecimal("40.00"))).isEqualTo(DisabilityBand.AT_LEAST_40);
        assertThat(DisabilityBand.fromPercentage(new BigDecimal("100"))).isEqualTo(DisabilityBand.AT_LEAST_40);
    }

    @Test
    void legacyDerivation_nullStaysNull_andOutOfRangeIsRejected() {
        assertThat(DisabilityBand.fromPercentage(null)).isNull();
        assertThatThrownBy(() -> DisabilityBand.fromPercentage(new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DisabilityBand.fromPercentage(new BigDecimal("100.01"))).isInstanceOf(IllegalArgumentException.class);
    }
}
