package in.gov.jci.hrms.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AmountInWordsConverterTest {

    @Test
    void zeroOrNull_rendersRupeesZero() {
        assertThat(AmountInWordsConverter.toWords(null)).isEqualTo("Rupees Zero Only");
        assertThat(AmountInWordsConverter.toWords(BigDecimal.ZERO)).isEqualTo("Rupees Zero Only");
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("-500.00"))).isEqualTo("Rupees Zero Only");
    }

    @Test
    void wholeRupees_belowThousand() {
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("1.00"))).isEqualTo("Rupees One Only");
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("999.00"))).isEqualTo("Rupees Nine Hundred Ninety Nine Only");
    }

    @Test
    void thousandsLakhsAndCrores_useIndianGrouping() {
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("50000.00"))).isEqualTo("Rupees Fifty Thousand Only");
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("150000.00"))).isEqualTo("Rupees One Lakh Fifty Thousand Only");
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("12345678.00")))
                .isEqualTo("Rupees One Crore Twenty Three Lakh Forty Five Thousand Six Hundred Seventy Eight Only");
    }

    @Test
    void paise_areAppendedWhenPresent() {
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("50000.50"))).isEqualTo("Rupees Fifty Thousand and Fifty Paise Only");
        assertThat(AmountInWordsConverter.toWords(new BigDecimal("50000.00"))).doesNotContain("Paise");
    }
}
