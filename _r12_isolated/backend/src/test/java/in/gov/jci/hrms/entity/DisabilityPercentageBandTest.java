package in.gov.jci.hrms.entity;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The 5 approved certified-disability-percentage bands (PIMS Personal
 * Particulars Phase 2, Spec Section 84/87-88) - always derived from the
 * exact certified percentage, never independently stored. DIS11-21.
 */
class DisabilityPercentageBandTest {

    @Test // DIS11
    void band40to49() {
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("40"))).isEqualTo(DisabilityPercentageBand.PCT_40_49);
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("46"))).isEqualTo(DisabilityPercentageBand.PCT_40_49); // DIS16
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("49"))).isEqualTo(DisabilityPercentageBand.PCT_40_49);
    }

    @Test // DIS12
    void band50to59() {
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("50"))).isEqualTo(DisabilityPercentageBand.PCT_50_59);
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("55"))).isEqualTo(DisabilityPercentageBand.PCT_50_59); // DIS17
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("59"))).isEqualTo(DisabilityPercentageBand.PCT_50_59);
    }

    @Test // DIS13
    void band60to69() {
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("60"))).isEqualTo(DisabilityPercentageBand.PCT_60_69);
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("65"))).isEqualTo(DisabilityPercentageBand.PCT_60_69); // DIS18
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("69"))).isEqualTo(DisabilityPercentageBand.PCT_60_69);
    }

    @Test // DIS14
    void band70to79() {
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("70"))).isEqualTo(DisabilityPercentageBand.PCT_70_79);
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("75"))).isEqualTo(DisabilityPercentageBand.PCT_70_79); // DIS19
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("79"))).isEqualTo(DisabilityPercentageBand.PCT_70_79);
    }

    @Test // DIS15
    void band80Plus() {
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("80"))).isEqualTo(DisabilityPercentageBand.PCT_80_PLUS);
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("85"))).isEqualTo(DisabilityPercentageBand.PCT_80_PLUS); // DIS20
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("100"))).isEqualTo(DisabilityPercentageBand.PCT_80_PLUS);
    }

    @Test // DIS21 - "Do not convert 35% into 40%-49%" (Spec Section 88)
    void belowFortyDerivesToNoBand() {
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("35"))).isNull();
        assertThat(DisabilityPercentageBand.forExact(new BigDecimal("0"))).isNull();
        assertThat(DisabilityPercentageBand.forExact(BigDecimal.ZERO)).isNull();
    }

    @Test
    void nullPercentageDerivesToNoBand() {
        assertThat(DisabilityPercentageBand.forExact(null)).isNull();
    }

    @Test
    void outOfRangePercentageIsRejected() {
        assertThatThrownBy(() -> DisabilityPercentageBand.forExact(new BigDecimal("101"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DisabilityPercentageBand.forExact(new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
    }
}
